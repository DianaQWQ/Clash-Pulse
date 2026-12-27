package routeaudit

import (
	"net"
	"testing"
	"time"

	C "github.com/metacubex/mihomo/constant"
)

func TestClaudeAuditOnlyAcceptsTheTargetTunUID(t *testing.T) {
	ReadClaudeAudit(1234)
	flow := C.Metadata{
		Type: C.TUN, NetWork: C.TCP, Host: "example.org", DstPort: 443,
		RawSrcAddr: &net.TCPAddr{IP: net.ParseIP("192.0.2.1"), Port: 39999},
		RawDstAddr: &net.TCPAddr{IP: net.ParseIP("192.0.2.2"), Port: 443},
	}
	if Observe(&flow, func(net.Addr, net.Addr) int { return 4321 }) != nil {
		t.Fatal("a different app using the same destination was attributed to Claude")
	}
	ownUID := func(net.Addr, net.Addr) int { return 1234 }
	flow.Type = C.HTTP
	if Observe(&flow, ownUID) != nil {
		t.Fatal("an unverified inbound connection was attributed to Claude")
	}
	flow.Type = C.TUN
	finish := Observe(&flow, ownUID)
	if finish == nil {
		t.Fatal("the verified TUN connection was not observed")
	}
	finish(nil)
	if report := ReadClaudeAudit(-1); report.Failed != 1 || report.Routes[0].Target != "example.org:443" {
		t.Fatalf("incorrect report: %+v", report)
	}
	ReadClaudeAudit(1234)
	finish(nil)
	if report := ReadClaudeAudit(-1); report.Failed != 0 {
		t.Fatalf("the new check accepted a result from an old connection: %+v", report)
	}
}

type auditTestConnection struct {
	C.Connection
	adapter C.ProxyAdapter
}

func (c auditTestConnection) Chains() C.Chain {
	return C.Chain{c.adapter.Name(), "AI"}
}

func (c auditTestConnection) RouteAdapter() C.ProxyAdapter {
	return c.adapter
}

type auditTestAdapter struct {
	C.ProxyAdapter
	kind C.AdapterType
	name string
	info C.ProxyInfo
}

func (a auditTestAdapter) Type() C.AdapterType { return a.kind }
func (a auditTestAdapter) Name() string        { return a.name }
func (a auditTestAdapter) Addr() string        { return "192.0.2.10:443" }
func (a auditTestAdapter) ProxyInfo() C.ProxyInfo {
	return a.info
}

func TestClaudeRouteReportsActualSelectedAdapter(t *testing.T) {
	for _, tc := range []struct {
		label, name, want string
		kind              C.AdapterType
		info              C.ProxyInfo
	}{
		{label: "custom direct", name: "looks like proxy", kind: C.Direct, want: "direct"},
		{label: "built-in fallback direct", name: "COMPATIBLE", kind: C.Compatible, want: "direct"},
		{label: "direct with another dialer", name: "chain", kind: C.Direct, info: C.ProxyInfo{DialerProxy: "Another"}, want: "unknown"},
		{label: "local VPS", name: "My VPS", kind: C.Hysteria2, want: "proxy"},
		{label: "reject", name: "Drop", kind: C.RejectDrop, want: "blocked"},
	} {
		t.Run(tc.label, func(t *testing.T) {
			got := classifyClaudeRoute(auditTestConnection{adapter: auditTestAdapter{
				kind: tc.kind, name: tc.name, info: tc.info,
			}})
			if got.Kind != tc.want || got.Chain != "AI["+tc.name+"]" {
				t.Fatalf("unexpected route: %+v", got)
			}
			if tc.want == "proxy" && got.Endpoint != "192.0.2.10:443" {
				t.Fatalf("expected the selected node address, got %q", got.Endpoint)
			}
		})
	}
	if got := classifyClaudeRoute(nil).Kind; got != "failed" {
		t.Fatalf("nil dial result was reported as %q", got)
	}
}

func TestClaudeAuditStartsWithAnEmptyBoundedWindow(t *testing.T) {
	claudeAudit.Lock()
	claudeAudit.session = nil
	claudeAudit.Unlock()
	if report := ReadClaudeAudit(-1); report.Started {
		t.Fatalf("reading opened a check: %+v", report)
	}
	report := ReadClaudeAudit(1234)
	if !report.Started || report.Seconds != int(claudeAuditDuration/time.Second) {
		t.Fatalf("unexpected start: %+v", report)
	}
	claudeAudit.Lock()
	for i := 0; i < claudeAuditHistory+2; i++ {
		claudeAudit.session.report.add(claudeRoute{Kind: "direct"})
	}
	claudeAudit.session.deadline = time.Now().Add(-time.Second)
	claudeAudit.Unlock()
	report = ReadClaudeAudit(-1)
	if report.Seconds != 0 || report.Direct != claudeAuditHistory+2 || len(report.Routes) != claudeAuditHistory {
		t.Fatalf("incorrect totals or history after expiration: %+v", report)
	}
	if report = ReadClaudeAudit(1234); report.Direct != 0 || len(report.Routes) != 0 {
		t.Fatalf("new check retained old traffic: %+v", report)
	}
}

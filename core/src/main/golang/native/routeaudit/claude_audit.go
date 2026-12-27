package routeaudit

import (
	"net"
	"slices"
	"sync"
	"time"

	C "github.com/metacubex/mihomo/constant"
)

const claudeAuditDuration = 90 * time.Second
const claudeAuditHistory = 12

type claudeRoute struct {
	Kind     string `json:"kind"`
	Target   string `json:"target"`
	Network  string `json:"network"`
	Chain    string `json:"chain,omitempty"`
	Endpoint string `json:"endpoint,omitempty"`
}

type ClaudeAuditReport struct {
	Started bool          `json:"started"`
	Seconds int           `json:"seconds"`
	Proxy   int           `json:"proxy"`
	Direct  int           `json:"direct"`
	Blocked int           `json:"blocked"`
	Failed  int           `json:"failed"`
	Unknown int           `json:"unknown"`
	Routes  []claudeRoute `json:"routes"`
}

type claudeAuditSession struct {
	uid      int
	deadline time.Time
	report   ClaudeAuditReport
}

var claudeAudit struct {
	sync.Mutex
	session *claudeAuditSession
}

// A nonnegative UID starts a new check. A negative UID reads the current check.
func ReadClaudeAudit(uid int) ClaudeAuditReport {
	claudeAudit.Lock()
	defer claudeAudit.Unlock()

	now := time.Now()
	if uid >= 0 {
		claudeAudit.session = &claudeAuditSession{
			uid: uid, deadline: now.Add(claudeAuditDuration),
			report: ClaudeAuditReport{Started: true},
		}
	}
	session := claudeAudit.session
	if session == nil {
		return ClaudeAuditReport{}
	}
	report := session.report
	if remaining := session.deadline.Sub(now); remaining > 0 {
		report.Seconds = int((remaining + time.Second - 1) / time.Second)
	}
	report.Routes = slices.Clone(report.Routes)
	return report
}

func Observe(metadata *C.Metadata, queryUID func(net.Addr, net.Addr) int) func(C.Connection) {
	if metadata.Type != C.TUN || metadata.RawSrcAddr == nil || metadata.RawDstAddr == nil {
		return nil
	}
	claudeAudit.Lock()
	session := claudeAudit.session
	active := session != nil && time.Now().Before(session.deadline)
	claudeAudit.Unlock()
	if !active || queryUID(metadata.RawSrcAddr, metadata.RawDstAddr) != session.uid {
		return nil
	}

	target, network := metadata.RemoteAddress(), metadata.NetWork.String()
	return func(conn C.Connection) {
		route := classifyClaudeRoute(conn)
		route.Target, route.Network = target, network
		claudeAudit.Lock()
		defer claudeAudit.Unlock()
		if claudeAudit.session == session && time.Now().Before(session.deadline) {
			session.report.add(route)
		}
	}
}

func classifyClaudeRoute(conn C.Connection) claudeRoute {
	if conn == nil {
		return claudeRoute{Kind: "failed"}
	}
	route := claudeRoute{Kind: "unknown", Chain: conn.Chains().String()}
	outbound, ok := conn.(interface{ RouteAdapter() C.ProxyAdapter })
	if !ok || outbound.RouteAdapter() == nil {
		return route
	}
	adapter := outbound.RouteAdapter()
	switch adapter.Type() {
	case C.Direct, C.Compatible:
		if adapter.ProxyInfo().DialerProxy == "" {
			route.Kind = "direct"
		}
	case C.Reject, C.RejectDrop:
		route.Kind = "blocked"
	case C.Shadowsocks, C.ShadowsocksR, C.Snell, C.Socks5, C.Http, C.Vmess, C.Vless,
		C.Trojan, C.Hysteria, C.Hysteria2, C.WireGuard, C.Tuic, C.Ssh, C.Mieru,
		C.AnyTLS, C.Sudoku, C.Masque, C.TrustTunnel, C.ShadowQuic:
		route.Kind = "proxy"
		route.Endpoint = adapter.Addr()
	}
	return route
}

func (r *ClaudeAuditReport) add(route claudeRoute) {
	switch route.Kind {
	case "proxy":
		r.Proxy++
	case "direct":
		r.Direct++
	case "blocked":
		r.Blocked++
	case "failed":
		r.Failed++
	default:
		r.Unknown++
	}
	if len(r.Routes) == claudeAuditHistory {
		copy(r.Routes, r.Routes[1:])
		r.Routes = r.Routes[:claudeAuditHistory-1]
	}
	r.Routes = append(r.Routes, route)
}

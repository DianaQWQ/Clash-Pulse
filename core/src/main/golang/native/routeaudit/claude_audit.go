package routeaudit

import (
	"encoding/json"
	"net"
	"slices"
	"strconv"
	"sync"
	"time"

	C "github.com/metacubex/mihomo/constant"
)

const claudeAuditDuration = 90 * time.Second
const claudeAuditHistory = 12

type claudeRoute struct {
	Rule     string `json:"rule,omitempty"`
	At       int64  `json:"at"`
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

type session struct {
	deadline time.Time
	reports  map[int]*ClaudeAuditReport
}

var audit struct {
	sync.Mutex
	current *session
}

// Read never starts a session. A new selection replaces all previous UIDs.
func Audit(action string, encoded string) map[string]ClaudeAuditReport {
	audit.Lock()
	defer audit.Unlock()
	now := time.Now()
	switch action {
	case "clear":
		audit.current = nil
	case "stop":
		if audit.current != nil {
			audit.current.deadline = now
		}
	case "start":
		var ids []int
		audit.current = nil
		if json.Unmarshal([]byte(encoded), &ids) == nil && len(ids) > 0 && len(ids) <= 8 {
			s := &session{now.Add(claudeAuditDuration), make(map[int]*ClaudeAuditReport)}
			for _, uid := range ids {
				if uid < 0 {
					return nil
				}
				s.reports[uid] = &ClaudeAuditReport{Started: true}
			}
			audit.current = s
		}
	}
	out := make(map[string]ClaudeAuditReport)
	if s := audit.current; s != nil {
		for uid, report := range s.reports {
			copy := *report
			if remaining := s.deadline.Sub(now); remaining > 0 {
				copy.Seconds = int((remaining + time.Second - 1) / time.Second)
			}
			copy.Routes = slices.Clone(report.Routes)
			out[strconv.Itoa(uid)] = copy
		}
	}
	return out
}

func ObserveRule(metadata *C.Metadata, queryUID func(net.Addr, net.Addr) int, rule C.Rule) func(C.Connection) {
	if metadata.Type != C.TUN || metadata.RawSrcAddr == nil || metadata.RawDstAddr == nil {
		return nil
	}
	audit.Lock()
	s := audit.current
	active := s != nil && time.Now().Before(s.deadline)
	audit.Unlock()
	if !active {
		return nil
	}
	report := s.reports[queryUID(metadata.RawSrcAddr, metadata.RawDstAddr)]
	if report == nil {
		return nil
	}
	target, network := metadata.RemoteAddress(), metadata.NetWork.String()
	label := ""
	if rule != nil {
		label = rule.RuleType().String()
		if value := rule.Payload(); value != "" && len(value) <= 160 {
			label += "(" + value + ")"
		}
		label += " → " + rule.Adapter()
	}
	return func(conn C.Connection) {
		r := classifyClaudeRoute(conn)
		r.Target, r.Network, r.Rule, r.At = target, network, label, time.Now().UnixMilli()
		audit.Lock()
		defer audit.Unlock()
		if s == audit.current && time.Now().Before(s.deadline) {
			report.add(r)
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

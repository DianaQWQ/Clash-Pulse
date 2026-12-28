package tunnel

import (
	"context"
	"github.com/metacubex/mihomo/component/resolver"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/tunnel"
	"net"
	"net/http"
	"time"
)

const baseline = "www.gstatic.com"

// A fixed destination list prevents probes against arbitrary user-supplied hosts.
// DNS and adapter dialing are separate: a proxy may resolve the host remotely.
func Diagnose(group, host string) map[string]any {
	switch host {
	case baseline, "claude.ai", "chatgpt.com", "gemini.google.com", "www.github.com", "github.com":
	default:
		return map[string]any{"error": "target"}
	}
	p := tunnel.Proxies()[group]
	if p == nil {
		return map[string]any{"error": "group"}
	}
	dns := make(chan bool, 1)
	go func() {
		ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		ip, err := resolver.ResolveIP(ctx, host)
		dns <- err == nil && ip.IsValid() && !ip.IsUnspecified() && !ip.IsLoopback()
	}()
	test := func(name string) map[string]any {
		path := "/"
		if name == baseline {
			path = "/generate_204"
		}
		tr := &http.Transport{DisableKeepAlives: true, DialContext: func(ctx context.Context, network, address string) (net.Conn, error) {
			return p.DialContext(ctx, &C.Metadata{Host: name, DstPort: 443, NetWork: C.TCP, Type: C.INNER})
		}}
		defer tr.CloseIdleConnections()
		client := http.Client{Transport: tr, Timeout: 7 * time.Second, CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
		start := time.Now()
		res, err := client.Get("https://" + name + path)
		if err != nil {
			return map[string]any{"status": 0}
		}
		defer res.Body.Close()
		return map[string]any{"status": res.StatusCode, "ms": time.Since(start).Milliseconds()}
	}
	reference := make(chan map[string]any, 1)
	go func() { reference <- test(baseline) }()
	var result map[string]any
	if host != baseline {
		result = test(host)
	}
	ref := <-reference
	if host == baseline {
		result = ref
	}
	return map[string]any{"dns": <-dns, "target": result, "reference": ref}
}

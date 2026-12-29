package tunnel

import (
	"context"
	"encoding/json"
	C "github.com/metacubex/mihomo/constant"
	"github.com/metacubex/mihomo/tunnel"
	"io"
	"net"
	"net/http"
	"time"
)

// Dial the requested adapter, never silently fall back to the platform route.
func Probe(group string, target int) map[string]any {
	fail := map[string]any{"ms": -1}
	p := tunnel.Proxies()[group]
	if p == nil {
		return fail
	}
	host, path := "www.gstatic.com", "/generate_204"
	sites := [...]string{"claude.ai", "chatgpt.com", "gemini.google.com", "github.com", "www.google.com", "www.youtube.com", "www.cloudflare.com", "www.bilibili.com"}
	if target < 0 || target >= len(sites)+2 {
		return fail
	}
	if target >= 2 {
		host, path = sites[target-2], "/"
	} else if target == 1 {
		host, path = "ipwho.is", "/"
	}
	tr := &http.Transport{DisableKeepAlives: true, DialContext: func(ctx context.Context, network, address string) (net.Conn, error) {
		return p.DialContext(ctx, &C.Metadata{Host: host, DstPort: 443, NetWork: C.TCP, Type: C.INNER})
	}}
	defer tr.CloseIdleConnections()
	client := http.Client{Transport: tr, Timeout: 6 * time.Second, CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
	start := time.Now()
	req, err := http.NewRequest(http.MethodGet, "https://"+host+path, nil)
	if err != nil {
		return fail
	}
	if target >= 2 {
		req.Method = http.MethodHead
	}
	res, err := client.Do(req)
	if err != nil {
		if e, ok := err.(net.Error); ok && e.Timeout() {
			fail["timeout"] = true
		}
		return fail
	}
	defer res.Body.Close()
	ms := time.Since(start).Milliseconds()
	if target >= 2 {
		return map[string]any{"ms": ms, "status": res.StatusCode}
	}
	if target == 0 {
		if res.StatusCode != 204 {
			return fail
		}
		return map[string]any{"ms": ms}
	}
	return parseExit(res, ms)
}
func parseExit(res *http.Response, ms int64) map[string]any {
	fail := map[string]any{"ms": -1}
	var info struct {
		Success             bool
		IP, Country, Region string
		Connection          struct {
			ISP string
			ASN int
		}
	}
	if res.StatusCode != 200 || json.NewDecoder(io.LimitReader(res.Body, 32768)).Decode(&info) != nil || !info.Success || net.ParseIP(info.IP) == nil {
		return fail
	}
	return map[string]any{"ms": ms, "ip": info.IP, "country": info.Country, "region": info.Region, "isp": info.Connection.ISP, "asn": info.Connection.ASN}
}

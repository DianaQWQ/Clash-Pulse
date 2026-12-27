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
func Probe(group string, exit bool) map[string]any {
	fail := map[string]any{"ms": -1}
	p := tunnel.Proxies()[group]
	if p == nil {
		return fail
	}
	host, path := "www.gstatic.com", "/generate_204"
	if exit {
		host, path = "ipwho.is", "/"
	}
	tr := &http.Transport{DisableKeepAlives: true, DialContext: func(ctx context.Context, network, address string) (net.Conn, error) {
		return p.DialContext(ctx, &C.Metadata{Host: host, DstPort: 443, NetWork: C.TCP, Type: C.INNER})
	}}
	defer tr.CloseIdleConnections()
	client := http.Client{Transport: tr, Timeout: 6 * time.Second, CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
	start := time.Now()
	res, err := client.Get("https://" + host + path)
	if err != nil {
		return fail
	}
	defer res.Body.Close()
	ms := time.Since(start).Milliseconds()
	if !exit {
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

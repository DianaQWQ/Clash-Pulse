package tunnel

import (
	"github.com/metacubex/mihomo/adapter"
	"github.com/metacubex/mihomo/adapter/outbound"
	"github.com/metacubex/mihomo/adapter/outboundgroup"
	C "github.com/metacubex/mihomo/constant"
	P "github.com/metacubex/mihomo/constant/provider"
	"github.com/metacubex/mihomo/tunnel"
	"io"
	"net/http"
	"strings"
	"testing"
)

func TestPulseSelection(t *testing.T) {
	defer tunnel.UpdateProxies(tunnel.Proxies(), tunnel.Providers())
	proxies := map[string]C.Proxy{"DIRECT": adapter.NewProxy(outbound.NewDirect()), "Second": adapter.NewProxy(outbound.NewDirectWithOption(outbound.DirectOption{Name: "Second"}))}
	proxies["COMPATIBLE"] = proxies["DIRECT"]
	providers := map[string]P.ProxyProvider{}
	g, err := outboundgroup.ParseProxyGroup(map[string]any{"type": "select", "name": "Test", "proxies": []string{"DIRECT", "Second"}}, proxies, providers, nil, nil)
	if err != nil {
		t.Fatal(err)
	}
	proxies["Test"] = adapter.NewProxy(g)
	tunnel.UpdateProxies(proxies, providers)
	if !PatchSelector("Test", "Second") || g.Now() != "Second" {
		t.Fatal("valid selection failed")
	}
	if snapshot := Probe("Test", -1); snapshot["node"] != "Second" || snapshot["ms"] != -1 {
		t.Fatal("wrong local snapshot", snapshot)
	}
	if PatchSelector("Test", "removed") || g.Now() != "Second" {
		t.Fatal("accepted a stale node")
	}
	if PatchSelector("removed", "DIRECT") || PatchSelector("DIRECT", "Second") {
		t.Fatal("invalid group was accepted")
	}
	if Probe("removed", 1)["ms"] != -1 || Probe("removed", 0)["ms"] != -1 {
		t.Fatal("unexpected fallback")
	}
}

func TestPulseExitResponse(t *testing.T) {
	parse := func(body string, status int) map[string]any {
		return parseExit(&http.Response{StatusCode: status, Body: io.NopCloser(strings.NewReader(body))}, 123)
	}
	data := `{"ip":"192.0.2.1","success":true,"country":"Example","region":"Test","connection":{"isp":"Lab","asn":64501}}`
	r := parse(data, 200)
	if r["ip"] != "192.0.2.1" || r["country"] != "Example" || r["region"] != "Test" || r["isp"] != "Lab" || r["asn"] != 64501 {
		t.Fatal(r)
	}
	for _, bad := range []string{"{}", "bad", strings.Replace(data, "true", "false", 1), strings.Replace(data, "192.0.2.1", "invalid", 1)} {
		if parse(bad, 200)["ms"] != -1 {
			t.Fatalf("accepted invalid response")
		}
	}
	if parse(data, 429)["ms"] != -1 {
		t.Fatal("accepted failed request")
	}
}

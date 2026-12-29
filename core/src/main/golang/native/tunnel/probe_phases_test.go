package tunnel

import (
	"context"
	"crypto/tls"
	"errors"
	"net"
	"net/http"
	"net/http/httptrace"
	"testing"
)

func TestPhases(t *testing.T) {
	var p probePhases
	verify := func(err error, reason string) {
		t.Helper()
		out := map[string]any{}
		p.describe(out, err)
		if out["error"] != reason {
			t.Fatal(out)
		}
	}
	verify(&net.DNSError{Err: "not found"}, "dns")
	verify(errors.New("connection refused"), "dial")
	req, _ := http.NewRequest("HEAD", "https://example.invalid", nil)
	trace := httptrace.ContextClientTrace(p.trace(req).Context())
	trace.TLSHandshakeStart()
	verify(errors.New("handshake"), "tls")
	trace.TLSHandshakeDone(tls.ConnectionState{}, nil)
	verify(errors.New("response"), "http")
	p.dial.Store(12346)
	out := map[string]any{}
	p.describe(out, context.DeadlineExceeded)
	if out["timeout"] != true || out["dialMs"] != int64(12) || out["tlsMs"] == nil {
		t.Fatal(out)
	}
}

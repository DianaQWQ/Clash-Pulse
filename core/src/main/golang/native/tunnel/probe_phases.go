package tunnel

import (
	"crypto/tls"
	"errors"
	"net"
	"net/http"
	"net/http/httptrace"
	"sync/atomic"
	"time"
)

// Transport callbacks may still run after a timeout. Keep their data separate
// from the JSON response. A zero duration field means no completed phase.
type probePhases struct {
	dial     atomic.Int64
	tlsStart atomic.Int64
	tlsDone  atomic.Int64
}

func (p *probePhases) trace(req *http.Request) *http.Request {
	start := time.Now()
	t := &httptrace.ClientTrace{
		TLSHandshakeStart: func() { p.tlsStart.Store(time.Since(start).Microseconds() + 1) },
		TLSHandshakeDone: func(_ tls.ConnectionState, err error) {
			if err == nil {
				p.tlsDone.Store(time.Since(start).Microseconds() + 1)
			}
		},
	}
	return req.WithContext(httptrace.WithClientTrace(req.Context(), t))
}

func (p *probePhases) describe(out map[string]any, err error) {
	dial, end, start := p.dial.Load(), p.tlsDone.Load(), p.tlsStart.Load()
	if dial > 0 {
		out["dialMs"] = (dial - 1) / 1000
	}
	if start > 0 && end >= start {
		out["tlsMs"] = (end - start) / 1000
	}
	if err == nil {
		return
	}
	var dns *net.DNSError
	var network net.Error
	if errors.As(err, &network) && network.Timeout() {
		out["timeout"] = true
	}
	switch {
	case errors.As(err, &dns):
		out["error"] = "dns"
	case start == 0:
		out["error"] = "dial"
	case end == 0:
		out["error"] = "tls"
	default:
		out["error"] = "http"
	}
}

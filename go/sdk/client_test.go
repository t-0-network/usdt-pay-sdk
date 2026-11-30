package usdtpay

import (
	"context"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
	"time"

	"connectrpc.com/connect"
	"github.com/t-0-network/usdt-pay-sdk/go/sdk/gen/tzero/v1/pay/acquirer"
	"github.com/t-0-network/usdt-pay-sdk/go/sdk/gen/tzero/v1/pay/acquirer/acquirerconnect"
)

// Each call's deadline comes from its method's timeout option in the proto
// (tzero.v1.common.timeout): CreatePaymentIntent 10 s, GetPaymentQuote 30 s. A
// deadline on the caller's context replaces it.
func TestClientDeadlineComesFromMethodOption(t *testing.T) {
	timeouts := make(chan time.Duration, 1)
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		timeouts <- requestTimeout(t, r)
		w.WriteHeader(http.StatusNotImplemented)
	}))
	defer srv.Close()

	client, err := CreateClient(srv.URL, networkPrivateKey, acquirerconnect.NewAcquirerServiceClient)
	if err != nil {
		t.Fatalf("CreateClient: %v", err)
	}

	tests := []struct {
		name     string
		call     func(context.Context) error
		ctx      func() (context.Context, context.CancelFunc)
		min, max time.Duration
	}{
		{
			name: "CreatePaymentIntent",
			call: func(ctx context.Context) error {
				_, err := client.CreatePaymentIntent(ctx, connect.NewRequest(&acquirer.CreatePaymentIntentRequest{}))
				return err
			},
			min: 9 * time.Second, max: 10 * time.Second,
		},
		{
			name: "GetPaymentQuote",
			call: func(ctx context.Context) error {
				_, err := client.GetPaymentQuote(ctx, connect.NewRequest(&acquirer.GetPaymentQuoteRequest{}))
				return err
			},
			min: 29 * time.Second, max: 30 * time.Second,
		},
		{
			name: "caller deadline wins",
			call: func(ctx context.Context) error {
				_, err := client.GetPaymentQuote(ctx, connect.NewRequest(&acquirer.GetPaymentQuoteRequest{}))
				return err
			},
			ctx: func() (context.Context, context.CancelFunc) {
				return context.WithTimeout(context.Background(), 2*time.Second)
			},
			min: 1 * time.Second, max: 2 * time.Second,
		},
	}
	for _, tt := range tests {
		t.Run(tt.name, func(t *testing.T) {
			ctx, cancel := context.Background(), context.CancelFunc(func() {})
			if tt.ctx != nil {
				ctx, cancel = tt.ctx()
			}
			defer cancel()
			if err := tt.call(ctx); err == nil {
				t.Fatal("call succeeded against a server that answers 501")
			}
			if got := <-timeouts; got < tt.min || got > tt.max {
				t.Fatalf("request timeout = %v, want between %v and %v", got, tt.min, tt.max)
			}
		})
	}
}

// requestTimeout reads the deadline the client sent, from the Connect or the gRPC header.
func requestTimeout(t *testing.T, r *http.Request) time.Duration {
	if v := r.Header.Get("Connect-Timeout-Ms"); v != "" {
		ms, err := strconv.ParseInt(v, 10, 64)
		if err != nil {
			t.Errorf("Connect-Timeout-Ms = %q: %v", v, err)
		}
		return time.Duration(ms) * time.Millisecond
	}
	v := r.Header.Get("Grpc-Timeout")
	if v == "" {
		t.Errorf("the request carries no timeout header")
		return 0
	}
	units := map[string]time.Duration{"H": time.Hour, "M": time.Minute, "S": time.Second, "m": time.Millisecond, "u": time.Microsecond, "n": time.Nanosecond}
	unit, ok := units[v[len(v)-1:]]
	n, err := strconv.ParseInt(strings.TrimSpace(v[:len(v)-1]), 10, 64)
	if !ok || err != nil {
		t.Errorf("Grpc-Timeout = %q", v)
	}
	return time.Duration(n) * unit
}

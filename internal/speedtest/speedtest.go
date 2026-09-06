// Package speedtest measures download bandwidth by opening several
// concurrent HTTP connections to a large static file and counting bytes
// received over a fixed time window. It needs no external CLI or on-disk
// buffering: response bodies are read into a discard sink and only the
// byte count is kept.
//
// Several candidate URLs can be supplied: some public speed-test servers
// rate-limit concurrent downloads from one IP and answer 429, so a URL
// that cannot serve every connection is rejected and the next one is
// tried. Every measurement therefore uses the same number of connections,
// which keeps results comparable across frequencies.
package speedtest

import (
	"context"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

// Wrapper measures download bandwidth against one of several candidate
// URLs using a fixed number of parallel connections.
type Wrapper struct {
	urls        []string
	connections int
	duration    time.Duration
	client      *http.Client

	active  int    // index of the URL that last worked; tried first
	lastURL string // URL behind the most recent successful measurement
}

// New returns a Wrapper that downloads from the given URLs, trying them in
// order until one can serve all connections, using the given number of
// concurrent connections for the given duration.
func New(urls []string, connections int, duration time.Duration) *Wrapper {
	return &Wrapper{
		urls:        urls,
		connections: connections,
		duration:    duration,
		client:      &http.Client{},
	}
}

// DownloadSpeed measures aggregate download bandwidth in bytes/sec. It
// tries each configured URL until one succeeds, starting with whichever
// worked last, and reports every failure if none does.
func (w *Wrapper) DownloadSpeed() (int64, error) {
	var failures []string
	for i := range w.urls {
		idx := (w.active + i) % len(w.urls)
		speed, err := w.measure(w.urls[idx])
		if err == nil {
			w.active = idx
			w.lastURL = w.urls[idx]
			return speed, nil
		}
		failures = append(failures, fmt.Sprintf("%s: %v", hostOf(w.urls[idx]), err))
	}
	return 0, errors.New(strings.Join(failures, "; "))
}

// LastHost reports the host serving the most recent successful measurement.
func (w *Wrapper) LastHost() string { return hostOf(w.lastURL) }

func hostOf(raw string) string {
	if u, err := url.Parse(raw); err == nil && u.Host != "" {
		return u.Host
	}
	return raw
}

// connectTimeout bounds the setup phase. It is generous because a link that
// has just re-attached after a frequency change can be slow to complete DNS,
// TCP and TLS — none of which is charged against the measured window.
const connectTimeout = 30 * time.Second

// measure runs one full measurement window against a single URL. Setup is
// not part of the window: every connection is established first, and only
// once all of them are streaming does the clock start and byte counting
// begin. It fails unless every connection carries data for the whole
// window, so a server that throttles or rejects part of the connections is
// reported as unusable rather than yielding a measurement taken at reduced
// concurrency.
func (w *Wrapper) measure(target string) (int64, error) {
	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()

	var (
		total    int64
		wg       sync.WaitGroup
		ready    sync.WaitGroup
		mu       sync.Mutex
		firstErr error
	)
	open := make(chan struct{}) // closed to release the connections together

	// fail records the first error and stops the other connections, so a
	// rejected URL falls through to the next candidate immediately instead
	// of holding the full window open.
	fail := func(err error) {
		mu.Lock()
		if firstErr == nil {
			firstErr = err
		}
		mu.Unlock()
		cancel()
	}
	failed := func() error {
		mu.Lock()
		defer mu.Unlock()
		return firstErr
	}

	wg.Add(w.connections)
	ready.Add(w.connections)

	for i := 0; i < w.connections; i++ {
		go func() {
			defer wg.Done()

			// Every connection must report in, successful or not, or the
			// barrier below would wait forever.
			var once sync.Once
			markReady := func() { once.Do(ready.Done) }
			defer markReady()

			req, err := http.NewRequestWithContext(ctx, http.MethodGet, target, nil)
			if err != nil {
				fail(err)
				return
			}

			resp, err := w.client.Do(req)
			if err != nil {
				if ctx.Err() == nil {
					fail(fmt.Errorf("connect: %w", err))
				}
				return
			}
			defer resp.Body.Close()

			if resp.StatusCode != http.StatusOK {
				fail(errors.New(resp.Status))
				return
			}

			markReady()
			select {
			case <-open:
			case <-ctx.Done():
				return
			}

			n, err := io.Copy(io.Discard, resp.Body)
			atomic.AddInt64(&total, n)

			// The window normally ends by the context being cancelled
			// mid-read; anything else means this connection dropped early.
			if err != nil && ctx.Err() == nil {
				fail(fmt.Errorf("read: %w", err))
			}
		}()
	}

	setupGuard := time.AfterFunc(connectTimeout, func() {
		fail(errors.New("timed out establishing connections"))
	})
	ready.Wait()
	setupGuard.Stop()

	var windowStart time.Time
	if failed() == nil {
		windowStart = time.Now()
		window := time.AfterFunc(w.duration, cancel)
		defer window.Stop()
	}
	close(open)
	wg.Wait()

	if err := failed(); err != nil {
		return 0, err
	}
	if total == 0 {
		return 0, errors.New("no data received")
	}

	elapsed := time.Since(windowStart)
	if elapsed <= 0 {
		return 0, errors.New("measurement window too short")
	}
	return int64(float64(total) / elapsed.Seconds()), nil
}

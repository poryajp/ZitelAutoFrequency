// Command zitelautofreq finds the best-performing LTE frequency for a
// Zitel modem and locks the radio onto it, replacing github.com/Mahdi0024/
// ZitelAutoFrequency's C# implementation with a native Go binary.
//
// WARNING: running this tool changes the modem's locked frequency, which
// briefly drops the internet connection each time a candidate is tried.
package main

import (
	"flag"
	"fmt"
	"log"
	"net"
	"os"
	"sort"
	"strconv"
	"strings"
	"time"

	"zitelautofreq/internal/speedtest"
	"zitelautofreq/internal/zitel"
)

// defaultTestURLs are tried in order. Both serve every connection of a
// 4-way concurrent download; the second backs up the first in case a
// source starts throttling or becomes unreachable.
var defaultTestURLs = []string{
	"https://github.com/szalony9szymek/large/releases/download/free/large",
	"https://edge09.83.ir.cdn.ir/win/Windows.XP.Professional.SP3.Integrated.June.2014.Sata.rar?1788678964",
}

// speedtestAttempts bounds the retry loop so a permanently unreachable
// source cannot spin forever.
const speedtestAttempts = 5

func main() {
	address := flag.String("address", "http://192.168.0.254/cgi-bin/http.cgi", "modem admin API address")
	username := flag.String("username", "farabord", "modem admin username")
	password := flag.String("password", "farabord", "modem admin password")
	testURLs := flag.String("test-url", strings.Join(defaultTestURLs, ","), "comma-separated URLs of large files to download for the speed test, tried in order until one serves every connection")
	testConnections := flag.Int("test-connections", 4, "number of concurrent connections used for the speed test")
	testDuration := flag.Duration("test-duration", 7*time.Second, "how long to download for during each speed test run")
	testRuns := flag.Int("test-runs", 2, "speed test runs per frequency; the fastest run is the frequency's score")
	freqList := flag.String("frequencies", "42490,42690,42890", "comma-separated candidate EARFCN values to try")
	pingHost := flag.String("wait-host", "4.2.2.4:53", "host:port dialed to detect that internet connectivity has returned after a frequency change")
	settle := flag.Duration("settle", 5*time.Second, "how long to let a freshly reconnected link stabilize before measuring it")
	flag.Parse()

	frequencies, err := parseFrequencies(*freqList)
	if err != nil {
		log.Fatalf("invalid --frequencies: %v", err)
	}

	urls := parseList(*testURLs)
	if len(urls) == 0 {
		log.Fatal("--test-url must contain at least one URL")
	}
	if *testRuns < 1 {
		log.Fatal("--test-runs must be at least 1")
	}
	if *testConnections < 1 {
		log.Fatal("--test-connections must be at least 1")
	}

	client := zitel.NewClient(*address)

	sessionID, err := client.Login(*username, *password)
	if err != nil {
		log.Fatalf("login failed: %v", err)
	}

	fmt.Println(">>Getting current cell info...")
	cellInfo, err := client.GetCurrentCellInfo(sessionID)
	if err != nil {
		log.Fatalf("failed to get cell info: %v", err)
	}

	fmt.Printf(
		"->Current radio status:\n-->Cell id: %d\n-->Frequency: %d\n-->Locked: %t\n------------------------------\n",
		cellInfo.CellID, cellInfo.Frequency, cellInfo.Locked,
	)

	st := speedtest.New(urls, *testConnections, *testDuration)

	type sample struct {
		freq  int
		speed int64
	}
	results := []sample{{cellInfo.Frequency, testDownloadSpeed(st, *testRuns)}}

	for _, freq := range frequencies {
		if freq == cellInfo.Frequency {
			continue
		}

		fmt.Printf("->Setting freq to %d, CellId: %d\n", freq, cellInfo.CellID)
		ok, err := client.SetFrequency(freq, cellInfo.CellID, sessionID)
		if err != nil || !ok {
			fmt.Println(">>>>Failed to set frequency!")
			os.Exit(1)
		}

		fmt.Println("->Frequency set successfully, waiting for internet connection...")
		waitForInternet(*pingHost)

		// The first packet getting through does not mean the radio has
		// settled; measuring immediately would score the new frequency on a
		// link that is still ramping up.
		if *settle > 0 {
			fmt.Printf("->Connected, letting the link settle for %s...\n", *settle)
			time.Sleep(*settle)
		}

		results = append(results, sample{freq, testDownloadSpeed(st, *testRuns)})
	}

	sort.Slice(results, func(i, j int) bool { return results[i].speed > results[j].speed })
	fastest := results[0]

	fmt.Printf("->Fastest frequency was %d, configuring radio...\n", fastest.freq)
	ok, err := client.SetFrequency(fastest.freq, cellInfo.CellID, sessionID)
	if err != nil || !ok {
		fmt.Println(">>>>Failed to set frequency!")
		os.Exit(1)
	}
	fmt.Println("-->Frequency set successfully. Enjoy!")
}

func parseFrequencies(s string) ([]int, error) {
	parts := strings.Split(s, ",")
	freqs := make([]int, 0, len(parts))
	for _, p := range parts {
		v, err := strconv.Atoi(strings.TrimSpace(p))
		if err != nil {
			return nil, fmt.Errorf("%q: %w", p, err)
		}
		freqs = append(freqs, v)
	}
	return freqs, nil
}

// testDownloadSpeed scores a frequency by measuring it several times and
// keeping the fastest run. Throughput noise is one-sided — congestion, a
// throttling server or a slow TCP ramp-up can only make a link measure
// slower than it is, never faster — so the fastest run is the closest
// estimate of what the frequency can actually carry, and one unlucky run
// cannot push a good frequency out of the running.
func testDownloadSpeed(st *speedtest.Wrapper, runs int) int64 {
	fmt.Printf("->Testing download speed (%d runs)...\n", runs)

	var best int64
	for run := 1; run <= runs; run++ {
		speed := measureOnce(st)
		fmt.Printf("-->Run %d/%d: %.2f Mbps (via %s)\n", run, runs, mbps(speed), st.LastHost())
		if speed > best {
			best = speed
		}
	}

	fmt.Printf("-->Score (fastest of %d): %.2f Mbps\n", runs, mbps(best))
	fmt.Println("------------------------------")
	return best
}

func measureOnce(st *speedtest.Wrapper) int64 {
	for attempt := 1; ; attempt++ {
		speed, err := st.DownloadSpeed()
		if err == nil {
			return speed
		}

		fmt.Printf("->Speedtest failed: %v\n", err)
		if attempt == speedtestAttempts {
			log.Fatalf("speedtest failed %d times in a row, giving up", speedtestAttempts)
		}
		fmt.Println("->Trying again...")
		time.Sleep(2 * time.Second)
	}
}

func mbps(bytesPerSec int64) float64 { return float64(bytesPerSec) * 8 / 1_000_000 }

func parseList(s string) []string {
	var out []string
	for _, p := range strings.Split(s, ",") {
		if p = strings.TrimSpace(p); p != "" {
			out = append(out, p)
		}
	}
	return out
}

// waitForInternet blocks until a TCP handshake to hostport succeeds,
// mirroring the original's ping-based reconnect check without requiring
// raw-socket/ICMP privileges.
func waitForInternet(hostport string) {
	for {
		conn, err := net.DialTimeout("tcp", hostport, 2*time.Second)
		if err == nil {
			conn.Close()
			return
		}
		time.Sleep(1 * time.Second)
	}
}

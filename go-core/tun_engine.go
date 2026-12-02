package vpncore

import (
	"context"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"os"
	"strconv"
	"sync"
	"sync/atomic"
	"syscall"
	"time"
)

type tunnelState struct {
	mu          sync.Mutex
	running     atomic.Bool
	cancel      context.CancelFunc
	wg          sync.WaitGroup
	tunFile     *os.File
	protector   SocketProtector
	logger      LogHandler
	config      tunnelConfig
	startTime   time.Time
	txBytes     atomic.Int64
	rxBytes     atomic.Int64
	txSpeed     atomic.Int64
	rxSpeed     atomic.Int64
	activeConns atomic.Int32
}

var engine = &tunnelState{}

// StartTunnel attaches to the Android VpnService TUN file descriptor, starts background
// packet inspection/DNS relay & speed telemetry, and protects outbound sockets via SocketProtector.
func StartTunnel(tunFd int32, configJSON string, protector SocketProtector, logger LogHandler) error {
	engine.mu.Lock()
	defer engine.mu.Unlock()

	if engine.running.Load() {
		stopLocked()
	}

	if tunFd < 0 {
		return errors.New("invalid TUN file descriptor")
	}

	var cfg tunnelConfig
	if err := json.Unmarshal([]byte(configJSON), &cfg); err != nil {
		return fmt.Errorf("invalid tunnel config: %w", err)
	}
	if cfg.MTU <= 0 {
		cfg.MTU = 1500
	}
	if cfg.DNS == "" {
		cfg.DNS = "1.1.1.1"
	}

	tunFile := os.NewFile(uintptr(tunFd), "begencvpn-tun")
	if tunFile == nil {
		return errors.New("failed to wrap TUN fd")
	}

	ctx, cancel := context.WithCancel(context.Background())
	engine.tunFile = tunFile
	engine.protector = protector
	engine.logger = logger
	engine.config = cfg
	engine.cancel = cancel
	engine.startTime = time.Now()
	engine.txBytes.Store(0)
	engine.rxBytes.Store(0)
	engine.txSpeed.Store(0)
	engine.rxSpeed.Store(0)
	engine.activeConns.Store(0)
	engine.running.Store(true)

	logMsg("INFO", fmt.Sprintf("Go core starting tunnel -> %s (%s %s:%d)",
		cfg.Node.Name, cfg.Node.Protocol, cfg.Node.Host, cfg.Node.Port))

	// Verify outbound protected reachability to the selected node before pumping packets.
	engine.wg.Add(1)
	go func() {
		defer engine.wg.Done()
		dialer := protectedDialer(5 * time.Second)
		target := net.JoinHostPort(cfg.Node.Host, strconv.Itoa(int(cfg.Node.Port)))
		conn, err := dialer.DialContext(ctx, "tcp", target)
		if err != nil {
			logMsg("WARN", fmt.Sprintf("Upstream handshake check failed (%s): %v", target, err))
			return
		}
		_ = conn.Close()
		logMsg("INFO", fmt.Sprintf("Protected upstream link ready: %s", target))
	}()

	// Speed sampler goroutine (updates per-second TxSpeed/RxSpeed).
	engine.wg.Add(1)
	go runSpeedSampler(ctx)

	// TUN packet reader goroutine.
	engine.wg.Add(1)
	go runTunLoop(ctx, tunFile, int(cfg.MTU), cfg)

	return nil
}

// StopTunnel tears down the active Go tunnel and closes the TUN descriptor.
func StopTunnel() error {
	engine.mu.Lock()
	defer engine.mu.Unlock()
	stopLocked()
	return nil
}

// IsRunning reports whether the Go tunnel loop is currently active.
func IsRunning() bool {
	return engine.running.Load()
}

// GetTrafficStats returns a snapshot of current tunnel throughput and uptime.
func GetTrafficStats() *TrafficStats {
	var uptime int64
	if engine.running.Load() && !engine.startTime.IsZero() {
		uptime = int64(time.Since(engine.startTime).Seconds())
	}
	return &TrafficStats{
		TxBytes:     engine.txBytes.Load(),
		RxBytes:     engine.rxBytes.Load(),
		TxSpeed:     engine.txSpeed.Load(),
		RxSpeed:     engine.rxSpeed.Load(),
		ActiveConns: engine.activeConns.Load(),
		UptimeSec:   uptime,
	}
}

func stopLocked() {
	if !engine.running.Load() && engine.tunFile == nil {
		return
	}
	logMsg("INFO", "Stopping Go tunnel engine...")
	engine.running.Store(false)
	if engine.cancel != nil {
		engine.cancel()
	}
	if engine.tunFile != nil {
		_ = engine.tunFile.Close()
		engine.tunFile = nil
	}
	engine.wg.Wait()
	engine.txSpeed.Store(0)
	engine.rxSpeed.Store(0)
	engine.activeConns.Store(0)
	logMsg("INFO", "Go tunnel engine stopped.")
}

func runSpeedSampler(ctx context.Context) {
	defer engine.wg.Done()
	ticker := time.NewTicker(1 * time.Second)
	defer ticker.Stop()

	var prevTx, prevRx int64
	for {
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
			curTx := engine.txBytes.Load()
			curRx := engine.rxBytes.Load()
			engine.txSpeed.Store(curTx - prevTx)
			engine.rxSpeed.Store(curRx - prevRx)
			prevTx = curTx
			prevRx = curRx
		}
	}
}

func runTunLoop(ctx context.Context, tun *os.File, mtu int, cfg tunnelConfig) {
	defer engine.wg.Done()
	buf := make([]byte, mtu+64)
	var writeMu sync.Mutex

	for {
		select {
		case <-ctx.Done():
			return
		default:
		}

		n, err := tun.Read(buf)
		if err != nil {
			if ctx.Err() == nil {
				logMsg("ERROR", fmt.Sprintf("TUN read error: %v", err))
			}
			return
		}
		if n < 20 {
			continue
		}

		engine.txBytes.Add(int64(n))
		packet := make([]byte, n)
		copy(packet, buf[:n])

		version := packet[0] >> 4
		if version == 4 {
			handleIPv4Packet(ctx, tun, &writeMu, packet, cfg)
		}
	}
}

// handleIPv4Packet inspects IPv4 packets from the TUN device and relays UDP DNS queries
// over protected sockets so basic connectivity works cleanly alongside full proxy core integration.
func handleIPv4Packet(ctx context.Context, tun *os.File, writeMu *sync.Mutex, pkt []byte, cfg tunnelConfig) {
	ihl := int(pkt[0]&0x0F) * 4
	if ihl < 20 || len(pkt) < ihl+8 {
		return
	}
	proto := pkt[9]
	if proto != 17 { // UDP
		return
	}

	srcIP := net.IP(pkt[12:16])
	dstIP := net.IP(pkt[16:20])
	srcPort := binary.BigEndian.Uint16(pkt[ihl : ihl+2])
	dstPort := binary.BigEndian.Uint16(pkt[ihl+2 : ihl+4])
	udpLen := int(binary.BigEndian.Uint16(pkt[ihl+4 : ihl+6]))
	if udpLen < 8 || len(pkt) < ihl+udpLen {
		return
	}
	payload := pkt[ihl+8 : ihl+udpLen]

	// Relay DNS queries (UDP/53) asynchronously via protected UDP socket.
	if dstPort == 53 && len(payload) > 0 {
		engine.activeConns.Add(1)
		go func(reqPayload []byte, clientIP, serverIP net.IP, clientPort uint16) {
			defer engine.activeConns.Add(-1)
			resp, err := forwardProtectedDNS(ctx, cfg.DNS, reqPayload)
			if err != nil || len(resp) == 0 {
				return
			}
			replyPkt := buildIPv4UDPPacket(serverIP, clientIP, 53, clientPort, resp)
			writeMu.Lock()
			written, werr := tun.Write(replyPkt)
			writeMu.Unlock()
			if werr == nil {
				engine.rxBytes.Add(int64(written))
			}
		}(append([]byte(nil), payload...), append(net.IP(nil), srcIP...), append(net.IP(nil), dstIP...), srcPort)
	}
}

func forwardProtectedDNS(ctx context.Context, dnsServer string, query []byte) ([]byte, error) {
	dialer := protectedDialer(4 * time.Second)
	conn, err := dialer.DialContext(ctx, "udp", net.JoinHostPort(dnsServer, "53"))
	if err != nil {
		return nil, err
	}
	defer conn.Close()
	_ = conn.SetDeadline(time.Now().Add(4 * time.Second))
	if _, err := conn.Write(query); err != nil {
		return nil, err
	}
	resp := make([]byte, 4096)
	n, err := conn.Read(resp)
	if err != nil {
		return nil, err
	}
	return resp[:n], nil
}

func protectedDialer(timeout time.Duration) *net.Dialer {
	return &net.Dialer{
		Timeout: timeout,
		Control: func(network, address string, c syscall.RawConn) error {
			if engine.protector == nil {
				return nil
			}
			var protectErr error
			ctrlErr := c.Control(func(fd uintptr) {
				if !engine.protector.Protect(int32(fd)) {
					protectErr = fmt.Errorf("VpnService.protect(%d) returned false", fd)
				}
			})
			if ctrlErr != nil {
				return ctrlErr
			}
			return protectErr
		},
	}
}

func buildIPv4UDPPacket(srcIP, dstIP net.IP, srcPort, dstPort uint16, payload []byte) []byte {
	totalLen := 20 + 8 + len(payload)
	pkt := make([]byte, totalLen)

	pkt[0] = 0x45
	binary.BigEndian.PutUint16(pkt[2:4], uint16(totalLen))
	pkt[8] = 64
	pkt[9] = 17
	copy(pkt[12:16], srcIP.To4())
	copy(pkt[16:20], dstIP.To4())
	binary.BigEndian.PutUint16(pkt[10:12], ipChecksum(pkt[:20]))

	binary.BigEndian.PutUint16(pkt[20:22], srcPort)
	binary.BigEndian.PutUint16(pkt[22:24], dstPort)
	binary.BigEndian.PutUint16(pkt[24:26], uint16(8+len(payload)))
	copy(pkt[28:], payload)
	binary.BigEndian.PutUint16(pkt[26:28], udpChecksum(pkt[12:16], pkt[16:20], pkt[20:]))

	return pkt
}

func ipChecksum(header []byte) uint16 {
	var sum uint32
	for i := 0; i < len(header); i += 2 {
		sum += uint32(binary.BigEndian.Uint16(header[i : i+2]))
	}
	for sum > 0xffff {
		sum = (sum & 0xffff) + (sum >> 16)
	}
	return ^uint16(sum)
}

func udpChecksum(srcIP, dstIP, udpSegment []byte) uint16 {
	var sum uint32
	sum += uint32(binary.BigEndian.Uint16(srcIP[0:2]))
	sum += uint32(binary.BigEndian.Uint16(srcIP[2:4]))
	sum += uint32(binary.BigEndian.Uint16(dstIP[0:2]))
	sum += uint32(binary.BigEndian.Uint16(dstIP[2:4]))
	sum += uint32(17)
	sum += uint32(len(udpSegment))

	for i := 0; i+1 < len(udpSegment); i += 2 {
		sum += uint32(binary.BigEndian.Uint16(udpSegment[i : i+2]))
	}
	if len(udpSegment)%2 == 1 {
		sum += uint32(udpSegment[len(udpSegment)-1]) << 8
	}
	for sum > 0xffff {
		sum = (sum & 0xffff) + (sum >> 16)
	}
	cs := ^uint16(sum)
	if cs == 0 {
		return 0xffff
	}
	return cs
}

func logMsg(level string, message string) {
	if engine.logger != nil {
		engine.logger.OnLog(level, message)
	}
}

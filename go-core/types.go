package vpncore

// SocketProtector bridges Go outbound sockets to Android's VpnService.protect(fd).
type SocketProtector interface {
	Protect(fd int32) bool
}

// LogHandler receives structured runtime logs from the Go tunnel engine.
type LogHandler interface {
	OnLog(level string, message string)
}

// TrafficStats holds real-time tunnel telemetry exported to Kotlin via gomobile.
type TrafficStats struct {
	TxBytes     int64
	RxBytes     int64
	TxSpeed     int64
	RxSpeed     int64
	ActiveConns int32
	UptimeSec   int64
}

// serverNode is unexported so gomobile only sees JSON strings across the FFI boundary.
type serverNode struct {
	ID          string `json:"id"`
	Name        string `json:"name"`
	Protocol    string `json:"protocol"`
	Host        string `json:"host"`
	Port        int32  `json:"port"`
	UUID        string `json:"uuid,omitempty"`
	Security    string `json:"security,omitempty"`
	Network     string `json:"network,omitempty"`
	Path        string `json:"path,omitempty"`
	SNI         string `json:"sni,omitempty"`
	ALPN        string `json:"alpn,omitempty"`
	Fingerprint string `json:"fingerprint,omitempty"`
	PublicKey   string `json:"publicKey,omitempty"`
	ShortID     string `json:"shortId,omitempty"`
	RawLink     string `json:"rawLink"`
	LatencyMs   int64  `json:"latencyMs"`
}

type tunnelConfig struct {
	Node          serverNode `json:"node"`
	DNS           string     `json:"dns"`
	FallbackDNS   string     `json:"fallbackDns"`
	MTU           int32      `json:"mtu"`
	BypassLAN     bool       `json:"bypassLan"`
	EnableIPv6    bool       `json:"enableIpv6"`
	AllowInsecure bool       `json:"allowInsecure"`
}

type subscriptionPayload struct {
	URL                 string       `json:"url"`
	Name                string       `json:"name"`
	UploadBytes         int64        `json:"uploadBytes"`
	DownloadBytes       int64        `json:"downloadBytes"`
	TotalBytes          int64        `json:"totalBytes"`
	ExpireTimestamp     int64        `json:"expireTimestamp"`
	UpdateIntervalHours int32        `json:"updateIntervalHours"`
	SupportURL          string       `json:"supportUrl,omitempty"`
	Nodes               []serverNode `json:"nodes"`
}

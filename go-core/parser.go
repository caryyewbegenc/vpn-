package vpncore

import (
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"net/url"
	"strconv"
	"strings"
)

// ParseShareLink parses happ://, vless://, vmess://, trojan://, ss://, and hy2:// links into JSON.
func ParseShareLink(raw string) (string, error) {
	node, err := parseNodeLink(strings.TrimSpace(raw))
	if err != nil {
		return "", err
	}
	encoded, err := json.Marshal(node)
	if err != nil {
		return "", err
	}
	return string(encoded), nil
}

// ParseSubscriptionBody decodes a base64 or plain-text list of share links into a JSON array of ServerNode.
func ParseSubscriptionBody(rawBody string) (string, error) {
	nodes := parseNodesFromBody(rawBody)
	if len(nodes) == 0 {
		return "", errors.New("no valid server nodes found in payload")
	}
	encoded, err := json.Marshal(nodes)
	if err != nil {
		return "", err
	}
	return string(encoded), nil
}

func parseNodesFromBody(rawBody string) []serverNode {
	trimmed := strings.TrimSpace(rawBody)
	if trimmed == "" {
		return nil
	}

	// Attempt base64 decode when body does not directly look like URI lines.
	content := trimmed
	if !strings.Contains(trimmed, "://") {
		if decoded, err := decodeFlexibleBase64(trimmed); err == nil && strings.Contains(decoded, "://") {
			content = decoded
		}
	}

	lines := strings.Split(strings.ReplaceAll(content, "\r\n", "\n"), "\n")
	var nodes []serverNode
	for _, line := range lines {
		line = strings.TrimSpace(line)
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		if node, err := parseNodeLink(line); err == nil {
			nodes = append(nodes, node)
		}
	}
	return nodes
}

func parseNodeLink(raw string) (serverNode, error) {
	if raw == "" {
		return serverNode{}, errors.New("empty share link")
	}

	lower := strings.ToLower(raw)
	switch {
	case strings.HasPrefix(lower, "happ://"):
		return parseHappLink(raw)
	case strings.HasPrefix(lower, "vless://"):
		return parseStandardURI("VLESS", raw)
	case strings.HasPrefix(lower, "trojan://"):
		return parseStandardURI("Trojan", raw)
	case strings.HasPrefix(lower, "hysteria2://"), strings.HasPrefix(lower, "hy2://"):
		return parseStandardURI("Hysteria2", raw)
	case strings.HasPrefix(lower, "vmess://"):
		return parseVMessLink(raw)
	case strings.HasPrefix(lower, "ss://"):
		return parseShadowsocksLink(raw)
	default:
		// Support raw base64 encoded links without scheme.
		if decoded, err := decodeFlexibleBase64(raw); err == nil && strings.Contains(decoded, "://") {
			return parseNodeLink(strings.TrimSpace(decoded))
		}
		return serverNode{}, fmt.Errorf("unsupported protocol in link: %s", raw)
	}
}

func parseHappLink(raw string) (serverNode, error) {
	payload := strings.TrimSpace(raw[len("happ://"):])
	// Handle nested link forms like happ://vless://... or happ://add/https://...
	if strings.Contains(payload, "://") && !strings.HasPrefix(strings.ToLower(payload), "add/") {
		if strings.HasPrefix(strings.ToLower(payload), "http://") || strings.HasPrefix(strings.ToLower(payload), "https://") {
			return serverNode{}, errors.New("happ subscription URL detected; add via Subscriptions")
		}
		node, err := parseNodeLink(payload)
		if err == nil {
			node.RawLink = raw
			return node, nil
		}
	}

	if strings.HasPrefix(strings.ToLower(payload), "add/") {
		inner := strings.TrimPrefix(payload, "add/")
		inner = strings.TrimPrefix(inner, "ADD/")
		if decoded, err := url.QueryUnescape(inner); err == nil && strings.Contains(decoded, "://") {
			return parseNodeLink(decoded)
		}
	}

	// Attempt base64 decode for happ://crypt... or happ://<base64>
	candidate := payload
	if strings.HasPrefix(strings.ToLower(candidate), "crypt/") {
		candidate = strings.TrimPrefix(candidate, "crypt/")
	} else if strings.HasPrefix(strings.ToLower(candidate), "crypt") {
		if idx := strings.IndexAny(candidate, "/?"); idx != -1 {
			candidate = candidate[idx+1:]
		}
	}

	if decoded, err := decodeFlexibleBase64(candidate); err == nil {
		if strings.Contains(decoded, "://") {
			node, err := parseNodeLink(strings.TrimSpace(decoded))
			if err == nil {
				node.RawLink = raw
				return node, nil
			}
		}
		var jsonNode serverNode
		if json.Unmarshal([]byte(decoded), &jsonNode) == nil && jsonNode.Host != "" {
			if jsonNode.ID == "" {
				jsonNode.ID = hashID(raw)
			}
			if jsonNode.Protocol == "" {
				jsonNode.Protocol = "Happ"
			}
			jsonNode.RawLink = raw
			return jsonNode, nil
		}
	}

	// Fallback: parse as URI happ://token@host:port?params#name
	u, err := url.Parse(raw)
	if err == nil && u.Hostname() != "" {
		port := parsePort(u.Port(), 443)
		name := decodeFragment(u.Fragment, fmt.Sprintf("Happ %s:%d", u.Hostname(), port))
		q := u.Query()
		return serverNode{
			ID:        hashID(raw),
			Name:      name,
			Protocol:  "Happ",
			Host:      u.Hostname(),
			Port:      port,
			UUID:      u.User.Username(),
			Security:  firstNonEmpty(q.Get("security"), "tls"),
			Network:   firstNonEmpty(q.Get("type"), "tcp"),
			Path:      q.Get("path"),
			SNI:       firstNonEmpty(q.Get("sni"), u.Hostname()),
			ALPN:      q.Get("alpn"),
			RawLink:   raw,
			LatencyMs: -1,
		}, nil
	}

	return serverNode{}, errors.New("could not decode happ:// payload; if this is an encrypted subscription key, import via Subscriptions")
}

func parseStandardURI(protocol string, raw string) (serverNode, error) {
	u, err := url.Parse(raw)
	if err != nil {
		return serverNode{}, err
	}
	host := u.Hostname()
	if host == "" {
		return serverNode{}, errors.New("missing host")
	}
	port := parsePort(u.Port(), 443)
	q := u.Query()
	name := decodeFragment(u.Fragment, fmt.Sprintf("%s %s:%d", protocol, host, port))

	return serverNode{
		ID:          hashID(raw),
		Name:        name,
		Protocol:    protocol,
		Host:        host,
		Port:        port,
		UUID:        u.User.Username(),
		Security:    firstNonEmpty(q.Get("security"), "tls"),
		Network:     firstNonEmpty(q.Get("type"), "tcp"),
		Path:        firstNonEmpty(q.Get("path"), q.Get("serviceName")),
		SNI:         firstNonEmpty(q.Get("sni"), q.Get("peer"), host),
		ALPN:        q.Get("alpn"),
		Fingerprint: q.Get("fp"),
		PublicKey:   q.Get("pbk"),
		ShortID:     q.Get("sid"),
		RawLink:     raw,
		LatencyMs:   -1,
	}, nil
}

func parseVMessLink(raw string) (serverNode, error) {
	body := strings.TrimSpace(raw[len("vmess://"):])
	decoded, err := decodeFlexibleBase64(body)
	if err != nil {
		return serverNode{}, fmt.Errorf("invalid vmess base64: %w", err)
	}
	var payload struct {
		PS   string      `json:"ps"`
		Add  string      `json:"add"`
		Port interface{} `json:"port"`
		ID   string      `json:"id"`
		Net  string      `json:"net"`
		Type string      `json:"type"`
		Host string      `json:"host"`
		Path string      `json:"path"`
		TLS  string      `json:"tls"`
		SNI  string      `json:"sni"`
		ALPN string      `json:"alpn"`
		FP   string      `json:"fp"`
	}
	if err := json.Unmarshal([]byte(decoded), &payload); err != nil {
		return serverNode{}, fmt.Errorf("invalid vmess json: %w", err)
	}
	if payload.Add == "" {
		return serverNode{}, errors.New("missing vmess address")
	}

	port := int32(443)
	switch v := payload.Port.(type) {
	case float64:
		port = int32(v)
	case string:
		port = parsePort(v, 443)
	}

	name := strings.TrimSpace(payload.PS)
	if name == "" {
		name = fmt.Sprintf("VMess %s:%d", payload.Add, port)
	}

	return serverNode{
		ID:          hashID(raw),
		Name:        name,
		Protocol:    "VMess",
		Host:        payload.Add,
		Port:        port,
		UUID:        payload.ID,
		Security:    firstNonEmpty(payload.TLS, "none"),
		Network:     firstNonEmpty(payload.Net, "tcp"),
		Path:        payload.Path,
		SNI:         firstNonEmpty(payload.SNI, payload.Host, payload.Add),
		ALPN:        payload.ALPN,
		Fingerprint: payload.FP,
		RawLink:     raw,
		LatencyMs:   -1,
	}, nil
}

func parseShadowsocksLink(raw string) (serverNode, error) {
	body := strings.TrimSpace(raw[len("ss://"):])
	name := ""
	if idx := strings.Index(body, "#"); idx != -1 {
		name = decodeFragment(body[idx+1:], "")
		body = body[:idx]
	}
	if idx := strings.Index(body, "?"); idx != -1 {
		body = body[:idx]
	}

	var methodPass, hostPort string
	if at := strings.LastIndex(body, "@"); at != -1 {
		userPart := body[:at]
		hostPort = body[at+1:]
		if decoded, err := decodeFlexibleBase64(userPart); err == nil && strings.Contains(decoded, ":") {
			methodPass = decoded
		} else {
			methodPass = userPart
		}
	} else {
		decoded, err := decodeFlexibleBase64(body)
		if err != nil {
			return serverNode{}, errors.New("invalid shadowsocks encoding")
		}
		at := strings.LastIndex(decoded, "@")
		if at == -1 {
			return serverNode{}, errors.New("invalid shadowsocks structure")
		}
		methodPass = decoded[:at]
		hostPort = decoded[at+1:]
	}

	u, err := url.Parse("ss://" + hostPort)
	if err != nil || u.Hostname() == "" {
		return serverNode{}, errors.New("invalid shadowsocks host/port")
	}
	port := parsePort(u.Port(), 8388)
	if name == "" {
		name = fmt.Sprintf("SS %s:%d", u.Hostname(), port)
	}
	cipher := ""
	if colon := strings.Index(methodPass, ":"); colon != -1 {
		cipher = methodPass[:colon]
	}

	return serverNode{
		ID:        hashID(raw),
		Name:      name,
		Protocol:  "Shadowsocks",
		Host:      u.Hostname(),
		Port:      port,
		UUID:      methodPass,
		Security:  cipher,
		Network:   "tcp",
		RawLink:   raw,
		LatencyMs: -1,
	}, nil
}

func decodeFlexibleBase64(s string) (string, error) {
	cleaned := strings.TrimSpace(s)
	cleaned = strings.ReplaceAll(cleaned, "-", "+")
	cleaned = strings.ReplaceAll(cleaned, "_", "/")
	if mod := len(cleaned) % 4; mod != 0 {
		cleaned += strings.Repeat("=", 4-mod)
	}
	b, err := base64.StdEncoding.DecodeString(cleaned)
	if err != nil {
		return "", err
	}
	return string(b), nil
}

func decodeFragment(fragment string, fallback string) string {
	if fragment == "" {
		return fallback
	}
	if decoded, err := url.QueryUnescape(fragment); err == nil && strings.TrimSpace(decoded) != "" {
		return strings.TrimSpace(decoded)
	}
	return fragment
}

func parsePort(raw string, fallback int32) int32 {
	if raw == "" {
		return fallback
	}
	p, err := strconv.Atoi(raw)
	if err != nil || p <= 0 || p > 65535 {
		return fallback
	}
	return int32(p)
}

func firstNonEmpty(values ...string) string {
	for _, v := range values {
		if strings.TrimSpace(v) != "" {
			return strings.TrimSpace(v)
		}
	}
	return ""
}

func hashID(input string) string {
	sum := sha256.Sum256([]byte(input))
	return hex.EncodeToString(sum[:8])
}

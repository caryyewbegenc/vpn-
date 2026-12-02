package vpncore

import (
	"encoding/json"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"time"
)

// FetchSubscription downloads a subscription URL (Happ/V2Ray/Clash style), extracts
// Subscription-Userinfo & Profile headers, parses all server nodes, and returns JSON.
func FetchSubscription(subURL string, customName string) (string, error) {
	cleanedURL := strings.TrimSpace(subURL)
	if cleanedURL == "" {
		return "", fmt.Errorf("subscription URL is empty")
	}

	client := &http.Client{Timeout: 15 * time.Second}
	req, err := http.NewRequest(http.MethodGet, cleanedURL, nil)
	if err != nil {
		return "", err
	}
	req.Header.Set("User-Agent", "Happ/2.3.1 (Android; BegencVPN GoCore)")
	req.Header.Set("Accept", "*/*")

	resp, err := client.Do(req)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()

	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		return "", fmt.Errorf("subscription server returned HTTP %d", resp.StatusCode)
	}

	bodyBytes, err := io.ReadAll(io.LimitReader(resp.Body, 4*1024*1024))
	if err != nil {
		return "", err
	}

	payload := subscriptionPayload{
		URL:                 cleanedURL,
		Name:                strings.TrimSpace(customName),
		UpdateIntervalHours: 12,
		Nodes:               parseNodesFromBody(string(bodyBytes)),
	}

	// Parse Subscription-Userinfo: upload=123; download=456; total=789; expire=1735689600
	if userInfo := resp.Header.Get("Subscription-Userinfo"); userInfo != "" {
		parseUserInfoHeader(userInfo, &payload)
	}

	// Parse Profile-Title (often "base64:..." in Happ subscriptions)
	if payload.Name == "" {
		if title := resp.Header.Get("Profile-Title"); title != "" {
			payload.Name = decodeProfileHeader(title)
		}
	}
	if payload.Name == "" {
		if disp := resp.Header.Get("Content-Disposition"); disp != "" {
			if idx := strings.Index(strings.ToLower(disp), "filename="); idx != -1 {
				name := strings.Trim(disp[idx+9:], "\"' ")
				if unesc, err := url.QueryUnescape(name); err == nil {
					payload.Name = unesc
				} else {
					payload.Name = name
				}
			}
		}
	}
	if payload.Name == "" {
		if u, err := url.Parse(cleanedURL); err == nil && u.Hostname() != "" {
			payload.Name = u.Hostname()
		} else {
			payload.Name = "Subscription"
		}
	}

	if interval := resp.Header.Get("Profile-Update-Interval"); interval != "" {
		if h, err := strconv.Atoi(strings.TrimSpace(interval)); err == nil && h > 0 {
			payload.UpdateIntervalHours = int32(h)
		}
	}
	if support := resp.Header.Get("Support-Url"); support != "" {
		payload.SupportURL = strings.TrimSpace(support)
	}

	encoded, err := json.Marshal(payload)
	if err != nil {
		return "", err
	}
	return string(encoded), nil
}

// MeasureLatency performs a TCP handshake check against host:port and returns RTT in ms, or -1 on failure.
func MeasureLatency(host string, port int32, timeoutMs int32) int64 {
	if strings.TrimSpace(host) == "" || port <= 0 {
		return -1
	}
	timeout := time.Duration(timeoutMs) * time.Millisecond
	if timeout <= 0 {
		timeout = 3000 * time.Millisecond
	}
	start := time.Now()
	conn, err := net.DialTimeout("tcp", net.JoinHostPort(host, strconv.Itoa(int(port))), timeout)
	if err != nil {
		return -1
	}
	_ = conn.Close()
	rtt := time.Since(start).Milliseconds()
	if rtt < 1 {
		rtt = 1
	}
	return rtt
}

func parseUserInfoHeader(header string, payload *subscriptionPayload) {
	parts := strings.Split(header, ";")
	for _, part := range parts {
		kv := strings.SplitN(strings.TrimSpace(part), "=", 2)
		if len(kv) != 2 {
			continue
		}
		key := strings.ToLower(strings.TrimSpace(kv[0]))
		val, err := strconv.ParseInt(strings.TrimSpace(kv[1]), 10, 64)
		if err != nil {
			continue
		}
		switch key {
		case "upload":
			payload.UploadBytes = val
		case "download":
			payload.DownloadBytes = val
		case "total":
			payload.TotalBytes = val
		case "expire":
			payload.ExpireTimestamp = val
		}
	}
}

func decodeProfileHeader(raw string) string {
	trimmed := strings.TrimSpace(raw)
	if strings.HasPrefix(strings.ToLower(trimmed), "base64:") {
		encoded := strings.TrimSpace(trimmed[7:])
		if decoded, err := decodeFlexibleBase64(encoded); err == nil {
			return strings.TrimSpace(decoded)
		}
	}
	return trimmed
}

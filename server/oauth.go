package main

// OAuth proxy for TV/headless clients. Sessions remain in memory for 10 minutes;
// client secrets are environment-only and tokens are never logged or persisted.

import (
	"context"
	"crypto/rand"
	"crypto/sha256"
	"crypto/subtle"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"html"
	"io"
	"log"
	"net/http"
	"net/url"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"
)

const (
	oauthSessionTTL         = 10 * time.Minute
	oauthResultWait         = 50 * time.Second
	oauthResultKept         = time.Minute
	oauthMaxSessions        = 5000
	oauthMaxSessionsPerIP   = 20
	oauthStartBurst         = 3
	oauthStartRateSustained = 1
	// /auth/result gets its own per-IP budget: an honest device polls about
	// once per oauthResultWait hold (~12 requests over a session's TTL), so
	// this burst absorbs several concurrent NAT'd flows and polling can never
	// starve /auth/start's stricter session-creation budget above.
	oauthResultBurst         = 10
	oauthResultRateSustained = 1
	oauthBrowserStateBytes   = 18 // 144 bits, 24 base64url characters
	oauthPollSecretBytes     = 18 // independent device capability
	oauthPKCEVerifierLen     = 64
	oauthMaxCodeBytes        = 4096 // a pending session keeps its code; AniList's is about 1 KB
	oauthUpstreamTimeout     = 15 * time.Second
)

// oauthServiceConfig describes one configured upstream provider.
type oauthServiceConfig struct {
	ClientID     string
	ClientSecret string // empty ⇒ provider doesn't issue/require one (MAL w/ PKCE)
	AuthorizeURL string
	TokenURL     string
	Scopes       string
	UsePKCE      bool
	PKCEMethod   string // "plain" or "S256"
}

type oauthTokenResult struct {
	AccessToken  string `json:"accessToken,omitempty"`
	RefreshToken string `json:"refreshToken,omitempty"`
	ExpiresIn    int    `json:"expiresIn,omitempty"`
	Error        string `json:"error,omitempty"`
}

// oauthSession links browser state to a device-only poll capability. Only the
// poll secret digest is retained; acquire oauthProxy.mu before s.mu.
type oauthSession struct {
	browserState string
	pollDigest   [sha256.Size]byte
	service      string
	ip           string // who started it
	codeVerifier string // MAL PKCE; empty for AniList. Cleared after token exchange.
	createdAt    time.Time
	done         chan struct{}

	// code waits, from the provider's redirect, for the user to confirm the
	// sign-in with confirm, a secret only that redirect's page carries.
	// callbackClaimed makes the browser callback single-use before any
	// upstream exchange. Guarded by oauthProxy.mu, not s.mu.
	code            string
	confirm         string
	callbackClaimed bool

	// delivered: the result went out once, and goes resultKept later.
	// Guarded by oauthProxy.mu.
	delivered bool

	mu        sync.Mutex
	completed bool
	result    *oauthTokenResult

	// Test seam for deterministic concurrent waiter tests.
	waitStarted func()
}

// completeLocked publishes at most one terminal result. The caller holds s.mu.
func (s *oauthSession) completeLocked(r oauthTokenResult) bool {
	if s.completed {
		return false
	}
	s.completed = true
	s.result = &r
	s.codeVerifier = "" // Secret, not needed after exchange.
	close(s.done)
	return true
}

// wait blocks until the session is ready or ctx is cancelled. Result ownership
// transfers separately through oauthProxy.claimResult.
func (s *oauthSession) wait(ctx context.Context) error {
	if s.waitStarted != nil {
		s.waitStarted()
	}
	select {
	case <-s.done:
		return nil
	case <-ctx.Done():
		return ctx.Err()
	}
}

func (s *oauthSession) pkceVerifier() string {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.codeVerifier
}

type oauthProxy struct {
	baseURL   string
	services  map[string]oauthServiceConfig
	client    *http.Client
	clientIPs clientIPResolver
	// resultKept is how long a delivered result can be asked for again: the
	// connection may drop with it on the way.
	resultKept time.Duration

	mu            sync.Mutex
	browserStates map[string]*oauthSession
	pollDigests   map[[sha256.Size]byte]*oauthSession

	ipMu     sync.Mutex
	ipRate   map[string]*rateLimiter
	pollRate map[string]*rateLimiter
}

func newOAuthProxy(baseURL string, services map[string]oauthServiceConfig, clientIPs clientIPResolver) *oauthProxy {
	return &oauthProxy{
		baseURL:       strings.TrimRight(baseURL, "/"),
		services:      services,
		client:        &http.Client{Timeout: oauthUpstreamTimeout},
		resultKept:    oauthResultKept,
		clientIPs:     clientIPs,
		browserStates: make(map[string]*oauthSession),
		pollDigests:   make(map[[sha256.Size]byte]*oauthSession),
		ipRate:        make(map[string]*rateLimiter),
		pollRate:      make(map[string]*rateLimiter),
	}
}

// oauthConfigFromEnv returns disabled when OAUTH_BASE_URL is unset.
func oauthConfigFromEnv(clientIPs clientIPResolver) (*oauthProxy, bool) {
	base := os.Getenv("OAUTH_BASE_URL")
	if base == "" {
		return nil, false
	}
	services := map[string]oauthServiceConfig{}
	if id := os.Getenv("MAL_CLIENT_ID"); id != "" {
		services["mal"] = oauthServiceConfig{
			ClientID:     id,
			AuthorizeURL: "https://myanimelist.net/v1/oauth2/authorize",
			TokenURL:     "https://myanimelist.net/v1/oauth2/token",
			UsePKCE:      true,
			PKCEMethod:   "plain", // MAL rejects S256 despite RFC 7636
		}
	}
	if id, secret := os.Getenv("ANILIST_CLIENT_ID"), os.Getenv("ANILIST_CLIENT_SECRET"); id != "" && secret != "" {
		services["anilist"] = oauthServiceConfig{
			ClientID:     id,
			ClientSecret: secret,
			AuthorizeURL: "https://anilist.co/api/v2/oauth/authorize",
			TokenURL:     "https://anilist.co/api/v2/oauth/token",
		}
	}
	return newOAuthProxy(base, services, clientIPs), true
}

// registerOAuthRoutes mounts /auth/*; a nil proxy returns 503.
func registerOAuthRoutes(mux *http.ServeMux, p *oauthProxy) {
	if p == nil {
		mux.HandleFunc("/auth/", func(w http.ResponseWriter, r *http.Request) {
			http.Error(w, "OAuth proxy not configured", http.StatusServiceUnavailable)
		})
		return
	}
	mux.HandleFunc("/auth/start", p.handleStart)
	mux.HandleFunc("/auth/result", p.handleResult)
	mux.HandleFunc("/auth/done", p.handleDone)
	mux.HandleFunc("/auth/", p.handleAuthRoot)
}

// handleAuthRoot dispatches /auth/:service and /auth/:service/callback.
func (p *oauthProxy) handleAuthRoot(w http.ResponseWriter, r *http.Request) {
	rest := strings.TrimPrefix(r.URL.Path, "/auth/")
	parts := strings.SplitN(rest, "/", 2)
	if len(parts) == 0 || parts[0] == "" {
		http.NotFound(w, r)
		return
	}
	service := parts[0]
	if len(parts) == 1 {
		p.handleAuthorize(w, r, service)
		return
	}
	if parts[1] == "callback" {
		p.handleCallback(w, r, service)
		return
	}
	http.NotFound(w, r)
}

// POST /auth/start returns a device poll capability and authorization URL.
func (p *oauthProxy) handleStart(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store, private")
	if r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	ip, err := p.clientIPs.resolve(r)
	if err != nil {
		http.Error(w, "Invalid client address", http.StatusBadRequest)
		return
	}
	if !p.ipAllow(ip) {
		http.Error(w, "Rate limited", http.StatusTooManyRequests)
		return
	}

	var body struct {
		Service string `json:"service"`
	}
	if err := json.NewDecoder(io.LimitReader(r.Body, 512)).Decode(&body); err != nil {
		http.Error(w, "Invalid JSON", http.StatusBadRequest)
		return
	}
	cfg, ok := p.services[body.Service]
	if !ok {
		http.Error(w, "Unknown service", http.StatusBadRequest)
		return
	}

	// Generate trust-domain values outside the map lock; crypto/rand can block.
	var pollSecret string
	var sess *oauthSession
	for {
		pollSecret = randToken(oauthPollSecretBytes)
		sess = &oauthSession{
			browserState: randToken(oauthBrowserStateBytes),
			pollDigest:   digestPollSecret(pollSecret),
			service:      body.Service,
			ip:           ip,
			createdAt:    time.Now(),
			done:         make(chan struct{}),
		}
		if cfg.UsePKCE {
			sess.codeVerifier = randPKCEVerifier()
		}

		p.mu.Lock()
		if len(p.browserStates) >= oauthMaxSessions {
			p.mu.Unlock()
			http.Error(w, "Server busy", http.StatusServiceUnavailable)
			return
		}
		if p.openSessionsLocked(ip) >= oauthMaxSessionsPerIP {
			p.mu.Unlock()
			http.Error(w, "Too many open sign-ins", http.StatusTooManyRequests)
			return
		}
		if p.browserStates[sess.browserState] != nil || p.pollDigests[sess.pollDigest] != nil {
			p.mu.Unlock()
			continue
		}
		p.addSessionLocked(sess)
		p.mu.Unlock()
		break
	}

	resp := map[string]any{
		"session":   pollSecret,
		"url":       fmt.Sprintf("%s/auth/%s?state=%s", p.baseURL, url.PathEscape(body.Service), url.QueryEscape(sess.browserState)),
		"expiresIn": int(oauthSessionTTL.Seconds()),
	}
	writeJSON(w, http.StatusOK, resp)
}

// GET /auth/:service?state=X redirects to the upstream authorize URL.
func (p *oauthProxy) handleAuthorize(w http.ResponseWriter, r *http.Request, service string) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	cfg, ok := p.services[service]
	if !ok {
		http.NotFound(w, r)
		return
	}
	browserState := r.URL.Query().Get("state")
	p.mu.Lock()
	sess := p.browserStates[browserState]
	p.mu.Unlock()
	if sess == nil || sess.service != service {
		renderErrorPage(w, http.StatusNotFound, "This sign-in link is no longer valid. Start again from Plezy.")
		return
	}

	q := url.Values{
		"response_type": {"code"},
		"client_id":     {cfg.ClientID},
		"redirect_uri":  {p.redirectURI(service)},
		"state":         {sess.browserState},
	}
	if cfg.Scopes != "" {
		q.Set("scope", cfg.Scopes)
	}
	if cfg.UsePKCE {
		q.Set("code_challenge", sess.pkceVerifier()) // plain method ⇒ challenge == verifier
		q.Set("code_challenge_method", cfg.PKCEMethod)
	}
	http.Redirect(w, r, cfg.AuthorizeURL+"?"+q.Encode(), http.StatusFound)
}

// handleCallback finishes a sign-in in two steps. GET, the provider's redirect,
// keeps the code and asks the user to confirm: whoever started the sign-in gets
// its tokens, and a provider that knows the app redirects without asking, so a
// link somebody sent would otherwise hand them over. POST, the page's button,
// exchanges the code and renders a result page.
func (p *oauthProxy) handleCallback(w http.ResponseWriter, r *http.Request, service string) {
	if r.Method != http.MethodGet && r.Method != http.MethodPost {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	cfg, ok := p.services[service]
	if !ok {
		http.NotFound(w, r)
		return
	}
	if r.Method == http.MethodPost {
		p.confirmCallback(w, r, cfg, service)
		return
	}
	q := r.URL.Query()
	code := q.Get("code")
	if len(code) > oauthMaxCodeBytes {
		renderErrorPage(w, http.StatusBadRequest, "Sign-in failed. Please try again.")
		return
	}
	confirming := code != "" && q.Get("error") == ""
	p.mu.Lock()
	sess := p.browserStates[q.Get("state")]
	valid := sess != nil && sess.service == service && !sess.callbackClaimed
	var confirm string
	if valid && confirming {
		if sess.code != code {
			// A copy: the code is a slice of the whole request line.
			sess.code = strings.Clone(code)
			sess.confirm = randToken(oauthBrowserStateBytes)
		}
		confirm = sess.confirm
	} else if valid {
		sess.callbackClaimed = true
	}
	p.mu.Unlock()
	if !valid {
		renderErrorPage(w, http.StatusNotFound, "This sign-in link is no longer valid. Start again from Plezy.")
		return
	}

	if confirming {
		renderConfirmPage(w, sess.browserState, confirm)
		return
	}
	if upstreamErr := q.Get("error"); upstreamErr != "" {
		publicError := "authorization_failed"
		message := "Sign-in failed. Please try again."
		if upstreamErr == "access_denied" {
			publicError = "access_denied"
			message = "Sign-in was cancelled."
		}
		if !p.completeSession(sess, oauthTokenResult{Error: publicError}) {
			renderErrorPage(w, http.StatusNotFound, "This sign-in link is no longer valid. Start again from Plezy.")
			return
		}
		renderErrorPage(w, http.StatusOK, message)
		return
	}
	if !p.completeSession(sess, oauthTokenResult{Error: "missing_code"}) {
		renderErrorPage(w, http.StatusNotFound, "This sign-in link is no longer valid. Start again from Plezy.")
		return
	}
	renderErrorPage(w, http.StatusBadRequest, "Sign-in response was incomplete. Please try again.")
}

func (p *oauthProxy) confirmCallback(w http.ResponseWriter, r *http.Request, cfg oauthServiceConfig, service string) {
	r.Body = http.MaxBytesReader(w, r.Body, 1024)
	confirm := r.PostFormValue("confirm")
	p.mu.Lock()
	sess := p.browserStates[r.PostFormValue("state")]
	// Claim the callback before the upstream exchange: a replayed or
	// concurrent duplicate callback must never reach the provider again.
	// The poll entry stays live so the device still receives the result.
	valid := sess != nil && sess.service == service && !sess.callbackClaimed &&
		sess.confirm != "" && subtle.ConstantTimeCompare([]byte(sess.confirm), []byte(confirm)) == 1
	var code string
	if valid {
		sess.callbackClaimed = true
		code = sess.code
	}
	p.mu.Unlock()
	if !valid {
		renderErrorPage(w, http.StatusNotFound, "This sign-in link is no longer valid. Start again from Plezy.")
		return
	}

	// The code is spent once sent: a browser closed now must not lose the tokens.
	tok, err := p.exchangeCode(context.WithoutCancel(r.Context()), cfg, service, sess, code)
	if err != nil {
		log.Printf("oauth: %s token exchange failed: %v", service, err)
		if !p.completeSession(sess, oauthTokenResult{Error: "exchange_failed"}) {
			renderErrorPage(w, http.StatusNotFound, "This sign-in link is no longer valid. Start again from Plezy.")
			return
		}
		renderErrorPage(w, http.StatusBadGateway, "Couldn't complete sign-in. Please try again.")
		return
	}
	if !p.completeSession(sess, tok) {
		renderErrorPage(w, http.StatusNotFound, "This sign-in link is no longer valid. Start again from Plezy.")
		return
	}
	renderSuccessPage(w)
}

// GET /auth/result?session=X long-polls for one terminal result.
func (p *oauthProxy) handleResult(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store, private")
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	ip, err := p.clientIPs.resolve(r)
	if err != nil {
		http.Error(w, "Invalid client address", http.StatusBadRequest)
		return
	}
	pollDigest := digestPollSecret(r.URL.Query().Get("session"))
	p.mu.Lock()
	sess := p.pollDigests[pollDigest]
	p.mu.Unlock()
	if sess == nil {
		// Unknown capabilities are rejected before any budget is charged so
		// bogus requests cannot starve an honest poller; the generic 410 and
		// the 144-bit poll secret keep enumeration infeasible.
		http.Error(w, "Session not found", http.StatusGone)
		return
	}
	if ok, retryAfter := p.pollAllow(ip); !ok {
		if seconds := int((retryAfter + time.Second - 1) / time.Second); seconds > 0 {
			w.Header().Set("Retry-After", strconv.Itoa(seconds))
		}
		http.Error(w, "Rate limited", http.StatusTooManyRequests)
		return
	}

	ctx, cancel := context.WithTimeout(r.Context(), oauthResultWait)
	defer cancel()
	if err := sess.wait(ctx); err != nil {
		// Client should retry — session may still receive its callback.
		w.WriteHeader(http.StatusNoContent)
		return
	}
	result, ok := p.claimResult(pollDigest, sess)
	if !ok {
		http.Error(w, "Session not found", http.StatusGone)
		return
	}
	if result.Error != "" {
		writeJSON(w, http.StatusOK, map[string]any{"error": result.Error})
		return
	}
	writeJSON(w, http.StatusOK, result)
}

// GET /auth/done renders the static OAuth success page.
func (p *oauthProxy) handleDone(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	renderSuccessPage(w)
}

func (p *oauthProxy) exchangeCode(ctx context.Context, cfg oauthServiceConfig, service string, sess *oauthSession, code string) (oauthTokenResult, error) {
	form := url.Values{
		"grant_type":   {"authorization_code"},
		"code":         {code},
		"client_id":    {cfg.ClientID},
		"redirect_uri": {p.redirectURI(service)},
	}
	if cfg.ClientSecret != "" {
		form.Set("client_secret", cfg.ClientSecret)
	}
	if cfg.UsePKCE {
		form.Set("code_verifier", sess.pkceVerifier())
	}

	req, err := http.NewRequestWithContext(ctx, http.MethodPost, cfg.TokenURL, strings.NewReader(form.Encode()))
	if err != nil {
		return oauthTokenResult{}, err
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	req.Header.Set("Accept", "application/json")

	resp, err := p.client.Do(req)
	if err != nil {
		return oauthTokenResult{}, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return oauthTokenResult{}, fmt.Errorf("upstream HTTP %d", resp.StatusCode)
	}

	var parsed struct {
		AccessToken  string `json:"access_token"`
		RefreshToken string `json:"refresh_token"`
		ExpiresIn    int    `json:"expires_in"`
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 64*1024)).Decode(&parsed); err != nil {
		return oauthTokenResult{}, fmt.Errorf("decode: %w", err)
	}
	if parsed.AccessToken == "" {
		return oauthTokenResult{}, errors.New("missing access_token in upstream response")
	}
	return oauthTokenResult{
		AccessToken:  parsed.AccessToken,
		RefreshToken: parsed.RefreshToken,
		ExpiresIn:    parsed.ExpiresIn,
	}, nil
}

func (p *oauthProxy) redirectURI(service string) string {
	return fmt.Sprintf("%s/auth/%s/callback", p.baseURL, service)
}

// addSessionLocked installs both keys for one session after collision checks.
func (p *oauthProxy) addSessionLocked(sess *oauthSession) {
	p.browserStates[sess.browserState] = sess
	p.pollDigests[sess.pollDigest] = sess
}

// openSessionsLocked counts the sign-ins ip started that aren't over.
func (p *oauthProxy) openSessionsLocked(ip string) int {
	open := 0
	for _, sess := range p.browserStates {
		if sess.ip == ip {
			open++
		}
	}
	return open
}

// removeSessionLocked removes only entries still owned by sess.
func (p *oauthProxy) removeSessionLocked(sess *oauthSession) {
	if p.browserStates[sess.browserState] == sess {
		delete(p.browserStates, sess.browserState)
	}
	if p.pollDigests[sess.pollDigest] == sess {
		delete(p.pollDigests, sess.pollDigest)
	}
}

func (p *oauthProxy) completeSession(sess *oauthSession, result oauthTokenResult) bool {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.browserStates[sess.browserState] != sess || p.pollDigests[sess.pollDigest] != sess {
		return false
	}
	sess.mu.Lock()
	defer sess.mu.Unlock()
	return sess.completeLocked(result)
}

// claimResult ends the sign-in and returns its result, again for resultKept.
func (p *oauthProxy) claimResult(digest [sha256.Size]byte, sess *oauthSession) (oauthTokenResult, bool) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.pollDigests[digest] != sess {
		return oauthTokenResult{}, false
	}
	sess.mu.Lock()
	defer sess.mu.Unlock()
	if sess.result == nil {
		return oauthTokenResult{}, false
	}
	if !sess.delivered {
		sess.delivered = true
		delete(p.browserStates, sess.browserState)
		time.AfterFunc(p.resultKept, func() { p.forgetResult(digest, sess) })
	}
	return *sess.result, true
}

func (p *oauthProxy) forgetResult(digest [sha256.Size]byte, sess *oauthSession) {
	p.mu.Lock()
	defer p.mu.Unlock()
	if p.pollDigests[digest] == sess {
		delete(p.pollDigests, digest)
	}
	sess.mu.Lock()
	defer sess.mu.Unlock()
	sess.result = nil
}

// cleanup drops sessions past oauthSessionTTL.
func (p *oauthProxy) cleanup() {
	now := time.Now()
	p.mu.Lock()
	for _, sess := range p.browserStates {
		if now.Sub(sess.createdAt) > oauthSessionTTL {
			p.removeSessionLocked(sess)
		}
	}
	p.mu.Unlock()

	p.ipMu.Lock()
	cleanupRateLimiters(p.ipRate, now, nil)
	cleanupRateLimiters(p.pollRate, now, nil)
	p.ipMu.Unlock()
}

// ipAllow charges the strict per-IP session-creation budget for /auth/start.
func (p *oauthProxy) ipAllow(ip string) bool {
	ok, _ := p.chargeIP(p.ipRate, ip, oauthStartBurst, oauthStartRateSustained)
	return ok
}

// pollAllow charges the per-IP /auth/result budget, reporting the refill wait
// on denial so the handler can emit Retry-After.
func (p *oauthProxy) pollAllow(ip string) (bool, time.Duration) {
	return p.chargeIP(p.pollRate, ip, oauthResultBurst, oauthResultRateSustained)
}

func (p *oauthProxy) chargeIP(buckets map[string]*rateLimiter, ip string, burst, sustained int) (bool, time.Duration) {
	p.ipMu.Lock()
	defer p.ipMu.Unlock()
	rl, ok := buckets[ip]
	if !ok {
		rl = newRateLimiter(burst, sustained)
		buckets[ip] = rl
	}
	return rl.allowOrWaitAt(time.Now())
}

const successPageHTML = `<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Signed in</title><style>html,body{margin:0;height:100%}body{display:flex;flex-direction:column;align-items:center;justify-content:center;font-family:-apple-system,system-ui,sans-serif;background:#fff;color:#1a1a1a;text-align:center;padding:1em;box-sizing:border-box}@media(prefers-color-scheme:dark){body{background:#0f0f0f;color:#f5f5f5}}.check{width:72px;height:72px;margin-bottom:20px}h2{margin:0 0 8px;font-weight:600;font-size:1.25rem}p{margin:0;opacity:.7;font-size:.95rem}</style><body><svg class="check" viewBox="0 0 24 24"><circle cx="12" cy="12" r="10" fill="#22c55e"/><path d="M7 12.5l3 3 7-7" stroke="#fff" stroke-width="2" fill="none" stroke-linecap="round" stroke-linejoin="round"/></svg><h2>Signed in to Plezy</h2><p>You can close this tab and return to the app.</p></body>`

// Keep CSS percent literals outside Fprintf's format string.
const errorPagePrefix = `<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Sign-in failed</title><style>html,body{margin:0;height:100%}body{display:flex;flex-direction:column;align-items:center;justify-content:center;font-family:-apple-system,system-ui,sans-serif;background:#fff;color:#1a1a1a;text-align:center;padding:1em;box-sizing:border-box}@media(prefers-color-scheme:dark){body{background:#0f0f0f;color:#f5f5f5}}.x{width:72px;height:72px;margin-bottom:20px}h2{margin:0 0 8px;font-weight:600;font-size:1.25rem}p{margin:0;opacity:.7;font-size:.95rem}</style><body><svg class="x" viewBox="0 0 24 24"><circle cx="12" cy="12" r="10" fill="#ef4444"/><path d="M8 8l8 8M16 8l-8 8" stroke="#fff" stroke-width="2" fill="none" stroke-linecap="round"/></svg><h2>Sign-in failed</h2><p>`
const errorPageSuffix = `</p></body>`

// The page a provider's redirect ends on (renderConfirmPage).
const confirmPagePrefix = `<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Finish signing in</title><style>html,body{margin:0;height:100%}body{display:flex;flex-direction:column;align-items:center;justify-content:center;font-family:-apple-system,system-ui,sans-serif;background:#fff;color:#1a1a1a;text-align:center;padding:1em;box-sizing:border-box}@media(prefers-color-scheme:dark){body{background:#0f0f0f;color:#f5f5f5}}h2{margin:0 0 8px;font-weight:600;font-size:1.25rem}p{margin:0;max-width:26em;opacity:.7;font-size:.95rem}button{margin-top:24px;padding:12px 28px;border:0;border-radius:24px;background:#22c55e;color:#0f0f0f;font:inherit;font-weight:600;cursor:pointer}</style><body><h2>Finish signing in?</h2><p>Continue only if you started this sign-in in Plezy yourself. If someone sent you the link, close this page.</p><form method="post" action="callback"><input type="hidden" name="state" value="`
const confirmPageMiddle = `"><input type="hidden" name="confirm" value="`
const confirmPageSuffix = `"><button>Continue</button></form></body>`

func renderSuccessPage(w http.ResponseWriter) {
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.WriteHeader(http.StatusOK)
	io.WriteString(w, successPageHTML)
}

// renderConfirmPage asks the user to finish the sign-in. No other page may frame
// it: its button would be pressed for the user there.
func renderConfirmPage(w http.ResponseWriter, state, confirm string) {
	h := w.Header()
	h.Set("Content-Type", "text/html; charset=utf-8")
	h.Set("Cache-Control", "no-store, private")
	h.Set("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'")
	h.Set("Referrer-Policy", "no-referrer")
	w.WriteHeader(http.StatusOK)
	io.WriteString(w, confirmPagePrefix+html.EscapeString(state)+confirmPageMiddle+html.EscapeString(confirm)+confirmPageSuffix)
}

func renderErrorPage(w http.ResponseWriter, status int, message string) {
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.WriteHeader(status)
	io.WriteString(w, errorPagePrefix)
	io.WriteString(w, html.EscapeString(message))
	io.WriteString(w, errorPageSuffix)
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(v)
}

func digestPollSecret(secret string) [sha256.Size]byte {
	return sha256.Sum256([]byte(secret))
}

func randToken(numBytes int) string {
	b := make([]byte, numBytes)
	if _, err := rand.Read(b); err != nil {
		log.Fatalf("crypto/rand: %v", err)
	}
	return base64.RawURLEncoding.EncodeToString(b)
}

// randPKCEVerifier returns MAL's RFC 7636 §4.1 verifier alphabet.
func randPKCEVerifier() string {
	const alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
	b := make([]byte, oauthPKCEVerifierLen)
	if _, err := rand.Read(b); err != nil {
		log.Fatalf("crypto/rand: %v", err)
	}
	for i := range b {
		b[i] = alphabet[int(b[i])%len(alphabet)]
	}
	return string(b)
}

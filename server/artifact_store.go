package main

import (
	"crypto/rand"
	"errors"
	"io/fs"
	"log"
	"math/big"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"syscall"
	"time"
)

type artifactRemovalError struct {
	err error
}

func (e *artifactRemovalError) Error() string {
	return "artifact removal failed"
}

func (e *artifactRemovalError) Unwrap() error {
	return e.err
}

var errArtifactOutsideStore = errors.New("artifact path outside store")

func classifyRemovalError(err error) error {
	if err == nil || errors.Is(err, fs.ErrNotExist) {
		return nil
	}
	return err
}

func removeArtifact(removeFile func(string) error, root, path string) error {
	err := classifyRemovalError(removeFile(path))
	if err == nil {
		return nil
	}
	if !errors.Is(err, syscall.ENOTEMPTY) && !errors.Is(err, syscall.EEXIST) {
		return &artifactRemovalError{err: err}
	}
	if err := removeConfinedDirectory(root, path); err != nil {
		return &artifactRemovalError{err: err}
	}
	return nil
}

func removeConfinedDirectory(root, path string) error {
	info, err := os.Lstat(path)
	if err != nil {
		return classifyRemovalError(err)
	}
	if !info.IsDir() {
		return syscall.ENOTDIR
	}

	rootPath, err := filepath.Abs(root)
	if err != nil {
		return errArtifactOutsideStore
	}
	rootPath, err = filepath.EvalSymlinks(rootPath)
	if err != nil {
		return errArtifactOutsideStore
	}
	artifactPath, err := filepath.Abs(path)
	if err != nil {
		return errArtifactOutsideStore
	}
	artifactPath, err = filepath.EvalSymlinks(artifactPath)
	if err != nil {
		return errArtifactOutsideStore
	}
	relative, err := filepath.Rel(rootPath, artifactPath)
	if err != nil ||
		relative == "." ||
		relative == ".." ||
		filepath.IsAbs(relative) ||
		strings.HasPrefix(relative, ".."+string(filepath.Separator)) {
		return errArtifactOutsideStore
	}
	return os.RemoveAll(artifactPath)
}

const idChars = "abcdefghijklmnopqrstuvwxyz0123456789"

func generateID(alphabet string, length int) string {
	b := make([]byte, length)
	for i := range b {
		n, _ := rand.Int(rand.Reader, big.NewInt(int64(len(alphabet))))
		b[i] = alphabet[n.Int64()]
	}
	return string(b)
}

func validID(id string, length int) bool {
	if len(id) != length {
		return false
	}
	for _, ch := range id {
		if !strings.ContainsRune(idChars, ch) {
			return false
		}
	}
	return true
}

// pendingRemoval tracks an artifact that could not be deleted. Size is unknown
// when stat fails or the path is not a regular file.
type pendingRemoval struct {
	size      int64
	sizeKnown bool
}

type artifactEntry struct {
	Filename    string
	Size        int64
	ContentType string
	CreatedAt   time.Time
	ExpiresAt   time.Time
	// owner is the upload source charged for this entry. It is process-local:
	// entries loaded from disk have none and count only toward the store quota.
	owner string
}

type artifactStore struct {
	entries         map[string]artifactEntry
	pendingRemovals map[string]pendingRemoval
	dir             string
	name            string // log prefix, e.g. "logs"
	maxAge          time.Duration
	removeFile      func(string) error

	// Policy hooks and quota behavior.
	generateID     func() string
	idFromFilename func(filename string) (string, bool)
	// acceptLoaded returns the content type for a usable on-disk artifact.
	acceptLoaded func(filename string, size int64) (string, bool)
	// limit uses cost units: one per log, bytes per poster.
	limit       int64
	cost        func(size int64) int64
	pendingCost func(pending pendingRemoval) int64
	// evictToFit evicts oldest entries instead of rejecting when full.
	evictToFit bool
	// retryKnownDebtOnPut retries only size-accounted pending removals.
	retryKnownDebtOnPut bool
	errFull             error
	// ownerLimit caps the cost one upload source may hold, so a single source
	// cannot fill the shared quota (or, with evictToFit, evict everyone
	// else's entries). A source at its cap is refused with errOwnerFull, or
	// with evictToFit recycles its own oldest entries. Zero disables it.
	ownerLimit   int64
	errOwnerFull error
	ownerUsed    map[string]int64

	// Unaccounted pending removals are tracked only in pendingRemovals.
	used        int64 // accounted cost of live entries
	pendingDebt int64 // accounted cost of pending removals
	startupErr  error
	mu          sync.RWMutex
}

func (as *artifactStore) filePath(filename string) string {
	return filepath.Join(as.dir, filename)
}
func (as *artifactStore) accountedLocked() int64 {
	return as.used + as.pendingDebt
}

func (as *artifactStore) loadExisting(now time.Time) error {
	as.mu.Lock()
	defer as.mu.Unlock()

	files, err := os.ReadDir(as.dir)
	if err != nil {
		log.Printf("%s: failed to read dir %s: %v", as.name, as.dir, err)
		return nil
	}
	var removalErr error
	drop := func(file fs.DirEntry) {
		size, sizeKnown := dirEntrySize(file)
		removalErr = errors.Join(removalErr, as.removeUntrackedLocked(file.Name(), size, sizeKnown))
	}
	for _, file := range files {
		filename := file.Name()
		if file.IsDir() || strings.HasSuffix(filename, ".tmp") {
			drop(file)
			continue
		}
		id, ok := as.idFromFilename(filename)
		if !ok {
			drop(file)
			continue
		}
		info, infoErr := file.Info()
		if infoErr != nil || !info.Mode().IsRegular() {
			drop(file)
			continue
		}
		contentType, ok := as.acceptLoaded(filename, info.Size())
		if !ok {
			drop(file)
			continue
		}
		// Several extensions can map to one id; keep the first and drop the rest.
		if _, duplicate := as.entries[id]; duplicate {
			drop(file)
			continue
		}
		createdAt := info.ModTime()
		as.entries[id] = artifactEntry{
			Filename:    filename,
			Size:        info.Size(),
			ContentType: contentType,
			CreatedAt:   createdAt,
			ExpiresAt:   createdAt.Add(as.maxAge),
		}
		as.used += as.cost(info.Size())
	}
	removalErr = errors.Join(removalErr, as.cleanupExpiredLocked(now))
	removalErr = errors.Join(removalErr, as.evictOldestLocked(0))
	return removalErr
}

// put writes data to a quota-approved `<id><ext>` file charged to owner; an
// empty owner is charged only to the store quota.
func (as *artifactStore) put(owner string, data []byte, ext, contentType string, now time.Time) (string, artifactEntry, error) {
	as.mu.Lock()
	defer as.mu.Unlock()

	size := int64(len(data))
	cost := as.cost(size)
	// Reclaim what the quota can get back without touching live entries.
	// Removal failures stay accounted as debt instead of blocking the write.
	_ = as.retryPendingLocked(as.retryKnownDebtOnPut)
	_ = as.cleanupExpiredLocked(now)
	if owner != "" && as.ownerLimit > 0 {
		switch {
		case cost > as.ownerLimit:
			return "", artifactEntry{}, as.errFull
		case as.evictToFit:
			if err := as.evictOwnerOldestLocked(owner, as.ownerLimit-cost); err != nil {
				return "", artifactEntry{}, err
			}
		case as.ownerUsed[owner]+cost > as.ownerLimit:
			return "", artifactEntry{}, as.errOwnerFull
		}
	}
	var headroom int64
	if as.evictToFit {
		headroom = cost
	}
	if err := as.evictOldestLocked(headroom); err != nil {
		return "", artifactEntry{}, err
	}
	if as.accountedLocked()+cost > as.limit {
		return "", artifactEntry{}, as.errFull
	}

	id := as.generateID()
	for {
		if _, exists := as.entries[id]; !exists {
			// Free, or a disk error, which the write below reports.
			if _, err := os.Stat(as.filePath(id + ext)); err != nil {
				break
			}
		}
		id = as.generateID()
	}

	filename := id + ext
	path := as.filePath(filename)
	tmpPath := path + ".tmp"
	if err := os.WriteFile(tmpPath, data, 0644); err != nil {
		as.cleanupFailedTempLocked(tmpPath)
		return "", artifactEntry{}, err
	}
	if err := os.Rename(tmpPath, path); err != nil {
		as.cleanupFailedTempLocked(tmpPath)
		return "", artifactEntry{}, err
	}
	_ = os.Chtimes(path, now, now)

	entry := artifactEntry{
		Filename:    filename,
		Size:        size,
		ContentType: contentType,
		CreatedAt:   now,
		ExpiresAt:   now.Add(as.maxAge),
		owner:       owner,
	}
	as.entries[id] = entry
	as.used += cost
	if owner != "" {
		if as.ownerUsed == nil {
			as.ownerUsed = make(map[string]int64)
		}
		as.ownerUsed[owner] += cost
	}
	return id, entry, nil
}

// lookupEntry returns a live matching entry, deleting it if expired. The
// common non-expired hit takes only the read lock; expiry upgrades to the
// write lock and re-checks, since the entry may change while unlocked.
func (as *artifactStore) lookupEntry(
	id string,
	now time.Time,
	match func(artifactEntry) bool,
) (artifactEntry, bool, error) {
	as.mu.RLock()
	entry, ok := as.entries[id]
	as.mu.RUnlock()
	if !ok || (match != nil && !match(entry)) {
		return artifactEntry{}, false, nil
	}
	if now.Before(entry.ExpiresAt) {
		return entry, true, nil
	}

	as.mu.Lock()
	defer as.mu.Unlock()
	// Delete only the exact entry observed above: a concurrent delete may
	// already have dropped it, and the id could since name a live artifact.
	if current, live := as.entries[id]; live && current == entry {
		if err := as.deleteEntryLocked(id); err != nil {
			return artifactEntry{}, false, err
		}
	}
	return artifactEntry{}, false, nil
}

func (as *artifactStore) cleanup(now time.Time) error {
	as.mu.Lock()
	defer as.mu.Unlock()
	return as.cleanupLocked(now)
}

func (as *artifactStore) cleanupLocked(now time.Time) error {
	removalErr := as.retryPendingLocked(false)
	removalErr = errors.Join(removalErr, as.cleanupExpiredLocked(now))
	return errors.Join(removalErr, as.evictOldestLocked(0))
}

func (as *artifactStore) cleanupExpiredLocked(now time.Time) error {
	var removalErr error
	for id, entry := range as.entries {
		if !now.Before(entry.ExpiresAt) {
			removalErr = errors.Join(removalErr, as.deleteEntryLocked(id))
		}
	}
	return removalErr
}

// evictOldestLocked deletes oldest-first until headroom more cost units fit.
func (as *artifactStore) evictOldestLocked(headroom int64) error {
	for as.accountedLocked()+headroom > as.limit && len(as.entries) > 0 {
		var oldestID string
		var oldest artifactEntry
		for id, entry := range as.entries {
			if oldestID == "" || entry.CreatedAt.Before(oldest.CreatedAt) {
				oldestID = id
				oldest = entry
			}
		}
		if err := as.deleteEntryLocked(oldestID); err != nil {
			return err
		}
	}
	return nil
}

// evictOwnerOldestLocked deletes owner's oldest entries until it holds at
// most maxUsed cost units.
func (as *artifactStore) evictOwnerOldestLocked(owner string, maxUsed int64) error {
	for as.ownerUsed[owner] > maxUsed {
		var oldestID string
		var oldest artifactEntry
		for id, entry := range as.entries {
			if entry.owner == owner && (oldestID == "" || entry.CreatedAt.Before(oldest.CreatedAt)) {
				oldestID = id
				oldest = entry
			}
		}
		if oldestID == "" {
			return nil
		}
		if err := as.deleteEntryLocked(oldestID); err != nil {
			return err
		}
	}
	return nil
}

func (as *artifactStore) deleteEntryLocked(id string) error {
	entry, ok := as.entries[id]
	if !ok {
		return nil
	}
	if err := removeArtifact(as.removeFile, as.dir, as.filePath(entry.Filename)); err != nil {
		return err
	}
	delete(as.entries, id)
	cost := as.cost(entry.Size)
	as.used -= cost
	if entry.owner != "" {
		if remaining := as.ownerUsed[entry.owner] - cost; remaining > 0 {
			as.ownerUsed[entry.owner] = remaining
		} else {
			delete(as.ownerUsed, entry.owner)
		}
	}
	return nil
}

// removeUntrackedLocked deletes an unindexed file and records failed removal
// as pending debt.
func (as *artifactStore) removeUntrackedLocked(filename string, size int64, sizeKnown bool) error {
	if err := removeArtifact(as.removeFile, as.dir, as.filePath(filename)); err != nil {
		as.addPendingLocked(filename, size, sizeKnown)
		return err
	}
	as.dropPendingLocked(filename)
	return nil
}

func (as *artifactStore) retryPendingLocked(knownDebtOnly bool) error {
	var removalErr error
	for filename, pending := range as.pendingRemovals {
		if knownDebtOnly && !pending.sizeKnown {
			continue
		}
		if err := removeArtifact(as.removeFile, as.dir, as.filePath(filename)); err != nil {
			removalErr = errors.Join(removalErr, err)
			continue
		}
		as.dropPendingLocked(filename)
	}
	return removalErr
}

func (as *artifactStore) cleanupFailedTempLocked(tmpPath string) {
	size, sizeKnown := fileSize(tmpPath)
	_ = as.removeUntrackedLocked(filepath.Base(tmpPath), size, sizeKnown)
}

func (as *artifactStore) addPendingLocked(filename string, size int64, sizeKnown bool) {
	if _, exists := as.pendingRemovals[filename]; exists {
		return
	}
	pending := pendingRemoval{size: size, sizeKnown: sizeKnown}
	as.pendingRemovals[filename] = pending
	as.pendingDebt += as.pendingCost(pending)
}

func (as *artifactStore) dropPendingLocked(filename string) {
	pending, exists := as.pendingRemovals[filename]
	if !exists {
		return
	}
	delete(as.pendingRemovals, filename)
	as.pendingDebt -= as.pendingCost(pending)
}

func dirEntrySize(file fs.DirEntry) (int64, bool) {
	info, err := file.Info()
	if err != nil || !info.Mode().IsRegular() {
		return 0, false
	}
	return info.Size(), true
}

func fileSize(path string) (int64, bool) {
	info, err := os.Stat(path)
	if err != nil || !info.Mode().IsRegular() {
		return 0, false
	}
	return info.Size(), true
}

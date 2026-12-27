/* global browser, exportFunction */
(() => {
    const AD_NAG_KEYWORDS = [
        'adblock', 'ad-block', 'ad blocker', 'adblocker',
        'chặn quảng cáo', 'tắt quảng cáo', 'disable your ad',
        'turn off ad', 'whitelist us', 'allow ads'
    ];

    let policy = {
        pausedHosts: [],
        privatePausedHosts: [],
        antiNagUnlock: true,
        popupBlockStrict: true
    };
    let currentSpeed = 1.0;
    let currentAspectFill = false;
    let nagCheckCount = 0;
    let nagTimer = null;

    function currentHost() {
        try {
            return (window.location.hostname || '').toLowerCase();
        } catch (_e) {
            return '';
        }
    }

    function isHostPaused() {
        const host = currentHost();
        if (!host) return false;
        const isIncognito = Boolean(browser.extension && browser.extension.inIncognitoContext);
        const list = isIncognito ? policy.privatePausedHosts : policy.pausedHosts;
        return Array.isArray(list) && list.includes(host);
    }

    browser.runtime.sendMessage({ type: 'GET_POLICY' }).then((p) => {
        if (p && typeof p === 'object') {
            policy = p;
        }
    }).catch(() => {});

    // 1. Trusted <a target="_blank"> click detection (capture phase)
    document.addEventListener('click', (ev) => {
        if (!ev.isTrusted) return;
        let node = ev.target;
        while (node && node.nodeType === 1 && node.tagName !== 'A') {
            node = node.parentElement;
        }
        if (!node || node.tagName !== 'A') return;
        const href = node.href;
        if (!href || (!href.startsWith('http://') && !href.startsWith('https://'))) return;
        const target = (node.getAttribute('target') || '').trim().toLowerCase();
        if (target !== '_blank') return;

        // Ignore invisible full-viewport clickjack overlays
        const rect = node.getBoundingClientRect();
        const isHugeEmptyOverlay =
            rect.width > window.innerWidth * 0.85 &&
            rect.height > window.innerHeight * 0.85 &&
            (node.textContent || '').trim().length === 0;
        const style = window.getComputedStyle(node);
        if (isHugeEmptyOverlay || style.opacity === '0') return;

        browser.runtime.sendMessage({
            type: 'TRUSTED_BLANK_CLICK',
            url: href,
            ts: Date.now()
        }).catch(() => {});
    }, { capture: true, passive: true });

    // 2. Block unsolicited background window.open() popups
    try {
        if (typeof exportFunction === 'function' && window.wrappedJSObject) {
            const pageWin = window.wrappedJSObject;
            const origOpen = pageWin.open;
            if (typeof origOpen === 'function') {
                pageWin.open = exportFunction(function(url, name, features) {
                    if (policy.popupBlockStrict && !isHostPaused()) {
                        const active = navigator.userActivation && navigator.userActivation.isActive;
                        if (!active) {
                            browser.runtime.sendMessage({
                                type: 'POPUP_BLOCKED_DOM',
                                url: typeof url === 'string' ? url : ''
                            }).catch(() => {});
                            return null;
                        }
                    }
                    switch (arguments.length) {
                        case 0:
                            return origOpen.call(this);
                        case 1:
                            return origOpen.call(this, url);
                        case 2:
                            return origOpen.call(this, url, name);
                        default:
                            return origOpen.call(this, url, name, features);
                    }
                }, pageWin);
            }
        }
    } catch (_e) {
        // Ignore if page sandbox forbids wrapping
    }

    // 3. Video element discovery and controls
    function collectVideos(root, out) {
        if (!root) return;
        const vids = root.querySelectorAll ? root.querySelectorAll('video') : [];
        for (const v of vids) {
            out.push(v);
        }
        const all = root.querySelectorAll ? root.querySelectorAll('*') : [];
        for (const el of all) {
            if (el.shadowRoot) {
                collectVideos(el.shadowRoot, out);
            }
        }
    }

    function findTargetVideo() {
        const fs = document.fullscreenElement;
        if (fs) {
            if (fs.tagName === 'VIDEO') return fs;
            const fsVideos = [];
            collectVideos(fs, fsVideos);
            if (fsVideos.length > 0) return fsVideos[0];
        }
        const videos = [];
        collectVideos(document, videos);
        if (videos.length === 0) return null;

        videos.sort((a, b) => {
            const aPlaying = (!a.paused && !a.ended) ? 1 : 0;
            const bPlaying = (!b.paused && !b.ended) ? 1 : 0;
            if (aPlaying !== bPlaying) return bPlaying - aPlaying;
            const ra = a.getBoundingClientRect();
            const rb = b.getBoundingClientRect();
            return (rb.width * rb.height) - (ra.width * ra.height);
        });
        return videos[0];
    }

    function applySpeed(video, speed) {
        const clamped = Math.max(0.5, Math.min(3.0, Number(speed) || 1.0));
        currentSpeed = clamped;
        video.dataset.adbrowserSpeed = String(clamped);
        video.playbackRate = clamped;
        if (!video.dataset.adbrowserSpeedHook) {
            video.dataset.adbrowserSpeedHook = '1';
            video.addEventListener('ratechange', () => {
                const desired = parseFloat(video.dataset.adbrowserSpeed || '1.0');
                if (Math.abs(video.playbackRate - desired) > 0.01) {
                    video.playbackRate = desired;
                }
            });
        }
    }

    function applyAspectFill(video, fill) {
        currentAspectFill = Boolean(fill);
        video.style.setProperty('object-fit', currentAspectFill ? 'cover' : 'contain', 'important');
    }

    browser.runtime.onMessage.addListener((msg) => {
        if (!msg || typeof msg !== 'object') return undefined;

        if (msg.type === 'SYNC_HOST_POLICY') {
            policy = {
                pausedHosts: Array.isArray(msg.pausedHosts) ? msg.pausedHosts : [],
                privatePausedHosts: Array.isArray(msg.privatePausedHosts) ? msg.privatePausedHosts : [],
                antiNagUnlock: msg.antiNagUnlock !== false,
                popupBlockStrict: msg.popupBlockStrict !== false
            };
            return undefined;
        }

        const video = findTargetVideo();
        if (!video) return undefined;

        if (msg.type === 'SET_SPEED') {
            applySpeed(video, msg.speed);
            return Promise.resolve({
                type: 'VIDEO_STATE',
                hasVideo: true,
                speed: currentSpeed,
                aspectFill: currentAspectFill
            });
        }

        if (msg.type === 'SEEK_BY') {
            const delta = Number(msg.delta) || 0;
            const maxDur = Number.isFinite(video.duration) ? video.duration : Infinity;
            video.currentTime = Math.max(0, Math.min(maxDur, (video.currentTime || 0) + delta));
            return Promise.resolve({
                type: 'VIDEO_STATE',
                hasVideo: true,
                speed: video.playbackRate || currentSpeed,
                aspectFill: currentAspectFill
            });
        }

        if (msg.type === 'SET_ASPECT_FILL') {
            applyAspectFill(video, msg.fill);
            return Promise.resolve({
                type: 'VIDEO_STATE',
                hasVideo: true,
                speed: video.playbackRate || currentSpeed,
                aspectFill: currentAspectFill
            });
        }

        if (msg.type === 'QUERY_VIDEO') {
            return Promise.resolve({
                type: 'VIDEO_STATE',
                hasVideo: true,
                speed: video.playbackRate || currentSpeed,
                aspectFill: currentAspectFill
            });
        }

        return undefined;
    });

    // 4. Anti-Nag Unlock: restore scroll & dismiss adblock-nag modals on top frame
    function runAntiNagUnlock() {
        if (window !== window.top) return;
        if (!policy.antiNagUnlock || isHostPaused()) return;
        if (document.fullscreenElement) return;
        if (!document.body) return;

        const htmlStyle = window.getComputedStyle(document.documentElement);
        const bodyStyle = window.getComputedStyle(document.body);
        const scrollLocked = htmlStyle.overflow === 'hidden' || bodyStyle.overflow === 'hidden';
        if (!scrollLocked) return;

        const vw = window.innerWidth;
        const vh = window.innerHeight;
        let hidNag = false;

        const candidates = document.querySelectorAll('div, section, aside');
        for (const el of candidates) {
            const st = window.getComputedStyle(el);
            if (st.position !== 'fixed' && st.position !== 'sticky') continue;
            if (st.display === 'none' || st.visibility === 'hidden') continue;
            const z = parseInt(st.zIndex || '0', 10);
            if (z < 100) continue;
            const rect = el.getBoundingClientRect();
            if (rect.width < vw * 0.45 || rect.height < vh * 0.3) continue;
            if (el.querySelector('video, input[type="password"]')) continue;

            const text = (el.textContent || '').toLowerCase();
            const isNag = AD_NAG_KEYWORDS.some((kw) => text.includes(kw));
            if (isNag) {
                el.style.setProperty('display', 'none', 'important');
                hidNag = true;
            }
        }

        if (hidNag) {
            document.documentElement.style.setProperty('overflow', 'auto', 'important');
            document.body.style.setProperty('overflow', 'auto', 'important');
        }
    }

    function scheduleAntiNagCheck() {
        if (window !== window.top || nagCheckCount >= 10) return;
        if (nagTimer) return;
        nagTimer = setTimeout(() => {
            nagTimer = null;
            nagCheckCount++;
            runAntiNagUnlock();
        }, 650);
    }

    if (window === window.top) {
        window.addEventListener('DOMContentLoaded', scheduleAntiNagCheck, { once: true });
        const observer = new MutationObserver(() => {
            if (nagCheckCount < 10) {
                scheduleAntiNagCheck();
            } else {
                observer.disconnect();
            }
        });
        observer.observe(document.documentElement, { childList: true, subtree: true });
    }
})();

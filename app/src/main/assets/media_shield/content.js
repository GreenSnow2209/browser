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

    // 2. Block unsolicited background window.open() popups safely
    function createBlockedWindowStub(pageWin) {
        try {
            if (typeof cloneInto === 'function') {
                return cloneInto({
                    closed: false,
                    opener: null,
                    name: '',
                    focus: function() {},
                    blur: function() {},
                    close: function() {},
                    postMessage: function() {},
                    location: { href: '' }
                }, pageWin, { cloneFunctions: true });
            }
        } catch (_e) {
            // Fallback to null if cloning is disallowed
        }
        return null;
    }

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
                            return createBlockedWindowStub(pageWin);
                        }
                    }
                    let opened = null;
                    switch (arguments.length) {
                        case 0:
                            opened = origOpen.call(this);
                            break;
                        case 1:
                            opened = origOpen.call(this, url);
                            break;
                        case 2:
                            opened = origOpen.call(this, url, name);
                            break;
                        default:
                            opened = origOpen.call(this, url, name, features);
                            break;
                    }
                    if (!opened && policy.popupBlockStrict && !isHostPaused()) {
                        return createBlockedWindowStub(pageWin);
                    }
                    return opened;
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
            if (el.querySelector('video, input[type="password"]') || el.querySelectorAll('img').length >= 3) continue;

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

    // 5. Lazy-loaded comic/story thumbnail rescue
    const LAZY_ATTRS = [
        'data-src', 'data-original', 'data-lazy-src', 'data-lazysrc',
        'data-src-img', 'data-echo', 'data-cfsrc', 'data-img', 'data-thumb', 'data-url'
    ];
    const PLACEHOLDER_SRC_RE = /(^|\/|_|-)(placeholder|loading|loader|spinner|blank|empty|pixel|spacer|1x1|lazyload|lazy-load|no-image|default-thumb)([._-]|$)/i;

    function normalizeImageUrl(raw) {
        if (typeof raw !== 'string') return '';
        const val = raw.trim();
        if (!val || val === 'about:blank' || val.startsWith('data:') || val.startsWith('javascript:')) return '';
        if (val.startsWith('//')) return window.location.protocol + val;
        if (val.startsWith('http://') || val.startsWith('https://') || val.startsWith('/')) return val;
        return '';
    }

    function isPlaceholderSrc(src) {
        const val = (src || '').trim();
        if (!val || val === 'about:blank' || val.startsWith('data:image/')) return true;
        return PLACEHOLDER_SRC_RE.test(val);
    }

    function pickLazyImageUrl(el, excludeSrc) {
        for (const attr of LAZY_ATTRS) {
            const candidate = normalizeImageUrl(el.getAttribute(attr));
            if (candidate && candidate !== excludeSrc && !PLACEHOLDER_SRC_RE.test(candidate)) {
                return candidate;
            }
        }
        return '';
    }

    function promoteLazyImage(el) {
        if (!el || el.nodeType !== 1) return;
        if (el.tagName === 'IMG') {
            const currentAttrSrc = (el.getAttribute('src') || '').trim();
            const failedLoad = el.complete && el.naturalWidth === 0 && currentAttrSrc.length > 0;
            if (isPlaceholderSrc(currentAttrSrc) || failedLoad) {
                const target = pickLazyImageUrl(el, failedLoad ? currentAttrSrc : '');
                if (target) {
                    el.setAttribute('src', target);
                }
            }
            const dataSrcset = (el.getAttribute('data-srcset') || '').trim();
            if (dataSrcset && !el.getAttribute('srcset')) {
                el.setAttribute('srcset', dataSrcset);
            }
            if (!el.dataset.adbrowserImgFallback) {
                el.dataset.adbrowserImgFallback = '1';
                el.addEventListener('error', () => {
                    if (el.dataset.adbrowserImgFallbackUsed) return;
                    const failedUrl = (el.getAttribute('src') || '').trim();
                    const alt = pickLazyImageUrl(el, failedUrl);
                    if (alt && alt !== failedUrl) {
                        el.dataset.adbrowserImgFallbackUsed = '1';
                        el.setAttribute('src', alt);
                    }
                }, { passive: true });
            }
        } else {
            const rawBg = el.getAttribute('data-bg') || el.getAttribute('data-background-image');
            const targetBg = normalizeImageUrl(rawBg);
            if (targetBg && (!el.style.backgroundImage || el.style.backgroundImage === 'none')) {
                el.style.backgroundImage = 'url("' + targetBg.replace(/"/g, '\\"') + '")';
            }
        }
    }

    let lazyObserver = null;
    function getLazyObserver() {
        if (lazyObserver || typeof IntersectionObserver !== 'function') return lazyObserver;
        lazyObserver = new IntersectionObserver((entries, obs) => {
            for (const entry of entries) {
                if (!entry.isIntersecting) continue;
                promoteLazyImage(entry.target);
                obs.unobserve(entry.target);
            }
        }, { rootMargin: '450px 0px' });
        return lazyObserver;
    }

    function scanLazyThumbnails() {
        if (!document.body) return;
        const selector = 'img[data-src], img[data-original], img[data-lazy-src], img[data-lazysrc], img[data-echo], img[data-cfsrc], [data-bg], [data-background-image]';
        const nodes = document.querySelectorAll(selector);
        const obs = getLazyObserver();
        const vh = window.innerHeight || 800;
        for (const el of nodes) {
            if (el.dataset.adbrowserLazyQueued) continue;
            el.dataset.adbrowserLazyQueued = '1';
            const rect = el.getBoundingClientRect();
            if (rect.top < vh + 450 && rect.bottom > -200) {
                promoteLazyImage(el);
            } else if (obs) {
                obs.observe(el);
            }
        }
    }

    // 6. Disarm invisible clickjack traps over video players & sync multi-video transitions
    const PLAYER_CONTROL_CLASS_RE = /(ytp-|vjs-|plyr|jw-|art-|dplayer|shaka-|control|progress|seek|play|pause|volume|fullscreen)/i;

    function isTransparentTrapOverlay(el, video) {
        if (!el || el === video || el === document.body || el === document.documentElement) return false;
        if (el.contains(video)) return false;
        if (video.contains(el)) return false;
        const cls = typeof el.className === 'string' ? el.className : '';
        if (PLAYER_CONTROL_CLASS_RE.test(cls)) return false;
        if (el.querySelector('button, input, [role="button"], [role="slider"], svg, video')) return false;
        if ((el.textContent || '').trim().length > 0) return false;

        const st = window.getComputedStyle(el);
        if (st.pointerEvents === 'none' || st.display === 'none' || st.visibility === 'hidden') return false;
        if (st.position !== 'absolute' && st.position !== 'fixed') return false;
        const bg = st.backgroundColor || '';
        const isTransparent = st.opacity === '0' || bg === 'transparent' || bg === 'rgba(0, 0, 0, 0)';
        return isTransparent && (el.tagName === 'A' || el.tagName === 'DIV' || el.tagName === 'INS');
    }

    function disarmVideoClickTraps() {
        if (isHostPaused() || !document.elementsFromPoint) return;
        const videos = [];
        collectVideos(document, videos);
        for (const video of videos) {
            if (!video.dataset.adbrowserVideoHook) {
                video.dataset.adbrowserVideoHook = '1';
                video.addEventListener('emptied', () => {
                    delete video.dataset.adbrowserSpeed;
                    setTimeout(disarmVideoClickTraps, 250);
                }, { passive: true });
                video.addEventListener('loadedmetadata', () => {
                    if (currentAspectFill) {
                        applyAspectFill(video, true);
                    }
                    setTimeout(disarmVideoClickTraps, 150);
                }, { passive: true });
            }
            if (video.parentElement) {
                for (const sibling of video.parentElement.children) {
                    if (isTransparentTrapOverlay(sibling, video)) {
                        sibling.style.setProperty('pointer-events', 'none', 'important');
                    }
                }
            }
            const rect = video.getBoundingClientRect();
            if (rect.width < 80 || rect.height < 60) continue;
            const cx = rect.left + rect.width * 0.5;
            const cy = rect.top + rect.height * 0.5;
            if (cx < 0 || cy < 0 || cx > window.innerWidth || cy > window.innerHeight) continue;
            const stack = document.elementsFromPoint(cx, cy);
            for (const el of stack) {
                if (el === video) break;
                if (isTransparentTrapOverlay(el, video)) {
                    el.style.setProperty('pointer-events', 'none', 'important');
                }
            }
        }
    }

    let domScanTimer = null;
    function scheduleDomEnhance() {
        if (domScanTimer) return;
        domScanTimer = setTimeout(() => {
            domScanTimer = null;
            scanLazyThumbnails();
            disarmVideoClickTraps();
        }, 150);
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

    if (document.readyState === 'loading') {
        window.addEventListener('DOMContentLoaded', () => {
            scheduleAntiNagCheck();
            scheduleDomEnhance();
        }, { once: true });
    } else {
        scheduleAntiNagCheck();
        scheduleDomEnhance();
    }

    window.addEventListener('scroll', scheduleDomEnhance, { passive: true });

    if (document.documentElement) {
        const observer = new MutationObserver(() => {
            scheduleDomEnhance();
            if (window === window.top && nagCheckCount < 10) {
                scheduleAntiNagCheck();
            }
        });
        observer.observe(document.documentElement, { childList: true, subtree: true });
    }
})();

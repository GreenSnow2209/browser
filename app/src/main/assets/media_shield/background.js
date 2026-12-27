/* global browser */

const UBLOCK_ID = 'uBlock0@raymondhill.net';
const NATIVE_APP = 'media_shield';

let nativePort = null;
let currentPolicy = {
    pausedHosts: [],
    privatePausedHosts: [],
    antiNagUnlock: true,
    popupBlockStrict: true
};

function connectNative() {
    try {
        const port = browser.runtime.connectNative(NATIVE_APP);
        nativePort = port;
        port.onMessage.addListener((msg) => {
            handleNativeMessage(msg);
        });
        port.onDisconnect.addListener(() => {
            if (nativePort === port) {
                nativePort = null;
            }
            setTimeout(connectNative, 1500);
        });
    } catch (_err) {
        nativePort = null;
    }
}

function postToNative(payload) {
    if (!nativePort) {
        connectNative();
    }
    if (nativePort) {
        try {
            nativePort.postMessage(payload);
        } catch (_err) {
            // Port might have just closed
        }
    }
}

async function sendToActiveTab(message) {
    try {
        const tabs = await browser.tabs.query({ active: true });
        for (const tab of tabs) {
            if (typeof tab.id === 'number') {
                browser.tabs.sendMessage(tab.id, message).then((resp) => {
                    if (resp && resp.type === 'VIDEO_STATE') {
                        postToNative(resp);
                    }
                }).catch(() => {});
            }
        }
    } catch (_err) {
        // Ignore query failures during startup
    }
}

async function broadcastPolicy() {
    try {
        const tabs = await browser.tabs.query({});
        const payload = Object.assign({ type: 'SYNC_HOST_POLICY' }, currentPolicy);
        for (const tab of tabs) {
            if (typeof tab.id === 'number') {
                browser.tabs.sendMessage(tab.id, payload).catch(() => {});
            }
        }
    } catch (_err) {
        // Ignore
    }
}

function handleNativeMessage(msg) {
    if (!msg || typeof msg !== 'object') return;

    switch (msg.type) {
    case 'SYNC_HOST_POLICY':
        currentPolicy = {
            pausedHosts: Array.isArray(msg.pausedHosts) ? msg.pausedHosts : [],
            privatePausedHosts: Array.isArray(msg.privatePausedHosts) ? msg.privatePausedHosts : [],
            antiNagUnlock: msg.antiNagUnlock !== false,
            popupBlockStrict: msg.popupBlockStrict !== false
        };
        broadcastPolicy();
        break;

    case 'SET_SPEED':
    case 'SEEK_BY':
    case 'SET_ASPECT_FILL':
    case 'QUERY_VIDEO':
        sendToActiveTab(msg);
        break;

    case 'UBLOCK_SITE_PAUSE':
        browser.runtime.sendMessage(UBLOCK_ID, {
            action: 'setSitePause',
            url: msg.url || '',
            host: msg.host || '',
            isPrivate: Boolean(msg.isPrivate),
            paused: Boolean(msg.paused)
        }).catch(() => {});
        break;

    case 'UBLOCK_CLEAR_PRIVATE':
        browser.runtime.sendMessage(UBLOCK_ID, {
            action: 'clearPrivatePauses'
        }).catch(() => {});
        break;
    }
}

browser.runtime.onMessage.addListener((msg) => {
    if (!msg || typeof msg !== 'object') return undefined;
    if (msg.type === 'GET_POLICY') {
        return Promise.resolve(currentPolicy);
    }
    if (msg.type === 'TRUSTED_BLANK_CLICK' || msg.type === 'POPUP_BLOCKED_DOM' || msg.type === 'VIDEO_STATE') {
        postToNative(msg);
    }
    return undefined;
});

connectNative();

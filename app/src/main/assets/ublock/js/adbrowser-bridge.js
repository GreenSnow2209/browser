/* global browser */
import µb from './background.js';

const COMPANION_ID = 'media-shield@greensnow.adbrowser';

function sanitizeHost(host) {
    return typeof host === 'string'
        ? host.trim().toLowerCase().replace(/[^a-z0-9.:-]/g, '')
        : '';
}

browser.runtime.onMessageExternal.addListener((message, sender) => {
    if (!sender || sender.id !== COMPANION_ID || !message || typeof message !== 'object') {
        return undefined;
    }

    if (message.action === 'setSitePause') {
        const host = sanitizeHost(message.host);
        const paused = Boolean(message.paused);
        if (message.isPrivate) {
            if (!host) {
                return Promise.resolve({ ok: false });
            }
            const rule = `@@||${host}^$document`;
            return (paused ? µb.addInMemoryFilter(rule) : µb.removeInMemoryFilter(rule))
                .then(() => ({ ok: true, mode: 'memory' }))
                .catch(() => ({ ok: false }));
        }
        const url = typeof message.url === 'string' && message.url ? message.url : `https://${host}/`;
        const changed = µb.toggleTrustedStatus(url, '', paused);
        return Promise.resolve({ ok: true, mode: 'persistent', changed });
    }

    if (message.action === 'clearPrivatePauses') {
        return µb.clearInMemoryFilters()
            .then(() => ({ ok: true }))
            .catch(() => ({ ok: false }));
    }

    return undefined;
});

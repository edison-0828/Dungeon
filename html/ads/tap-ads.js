(function (root) {
    'use strict';
    var active = false;
    var lastInterstitial = -Infinity;
    var LOAD_TIMEOUT = 15000;
    var PLAY_TIMEOUT = 300000;

    function api() {
        if (root.tap) return root.tap;
        if (typeof tap !== 'undefined') return tap;
        if (typeof GameGlobal !== 'undefined') return GameGlobal.tap;
        return null;
    }
    function unit(name) {
        return String((root.cinderAdConfig || {})[name] || '').trim();
    }
    function available(method, placement) {
        var sdk = api();
        return !!(sdk && typeof sdk[method] === 'function' && unit(placement));
    }
    function show(reward, onOk, onErr) {
        var method = reward ? 'createRewardedVideoAd' : 'createInterstitialAd';
        var placement = reward ? 'rewardUnit' : 'interstitialUnit';
        if (active) { onErr('busy'); return; }
        if (!available(method, placement)) { onErr('unavailable'); return; }
        if (!reward && Date.now() - lastInterstitial < 120000) { onErr('cooldown'); return; }
        active = true;
        if (!reward) lastInterstitial = Date.now();
        var ad, timer, closed = false;
        function finish(kind) {
            if (closed) return;
            closed = true;
            clearTimeout(timer);
            if (ad) {
                try { if (ad.offClose) ad.offClose(onClose); } catch (ignored) {}
                try { if (ad.offError) ad.offError(onError); } catch (ignored) {}
                try { if (ad.destroy) ad.destroy(); } catch (ignored) {}
            }
            active = false;
            if (kind === 'ended' || kind === 'closed') onOk(kind);
            else onErr(kind);
        }
        function onClose(result) {
            // Only explicit SDK completion qualifies for a reward.
            finish(reward && result && result.isEnded === true ? 'ended' : 'closed');
        }
        function onError() { finish('failed'); }
        try {
            ad = api()[method]({ adUnitId: unit(placement) });
            if (!ad || typeof ad.onClose !== 'function' || typeof ad.show !== 'function') {
                finish('unavailable'); return;
            }
            ad.onClose(onClose);
            if (ad.onError) ad.onError(onError);
            timer = setTimeout(function () { finish('timeout'); }, LOAD_TIMEOUT);
            Promise.resolve().then(function () {
                if (closed) return;
                return typeof ad.load === 'function' ? ad.load() : undefined;
            }).then(function () {
                if (closed) return;
                return ad.show();
            }).then(function () {
                if (closed) return;
                clearTimeout(timer);
                timer = setTimeout(function () { finish('timeout'); }, PLAY_TIMEOUT);
            }).catch(onError);
        } catch (error) { finish('failed'); }
    }
    root.cinderAds = {
        rewardedAvailable: function () { return available('createRewardedVideoAd', 'rewardUnit'); },
        interstitialAvailable: function () { return available('createInterstitialAd', 'interstitialUnit'); },
        showRewarded: function (ok, err) { show(true, ok, err); },
        showInterstitial: function (done) { show(false, done, done); }
    };
})(typeof window !== 'undefined' ? window : globalThis);

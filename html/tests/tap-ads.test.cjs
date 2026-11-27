const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const source = fs.readFileSync(path.join(__dirname, '../ads/tap-ads.js'), 'utf8');
const flush = () => new Promise(resolve => setImmediate(resolve));

function setup(options = {}) {
    const timers = new Map();
    const ads = [];
    let id = 0, time = 1000000;
    const context = { Promise, console,
        Date: { now: () => time },
        cinderAdConfig: { rewardUnit: 'h5-reward', interstitialUnit: 'h5-interstitial' },
        setTimeout(fn, delay) { timers.set(++id, { fn, delay }); return id; },
        clearTimeout(id) { timers.delete(id); }
    };
    function create() {
        if (options.createThrows) throw new Error('SDK init failed');
        const ad = {
            close: null, error: null, destroyed: false,
            onClose(fn) { this.close = fn; }, onError(fn) { this.error = fn; },
            offClose() {}, offError() {}, destroy() { this.destroyed = true; },
            load() { return options.load ? options.load() : Promise.resolve(); },
            show() { return options.show ? options.show() : Promise.resolve(); }
        };
        ads.push(ad); return ad;
    }
    if (!options.noSdk) context.tap = { createRewardedVideoAd: create, createInterstitialAd: create };
    vm.runInNewContext(source, context);
    const results = [];
    return { api: context.cinderAds, context, ads, timers, results,
        reward() { context.cinderAds.showRewarded(v => results.push(v), e => results.push(e)); },
        advance(ms) { time += ms; },
        timeout() { const [key, timer] = timers.entries().next().value; timers.delete(key); timer.fn(); }
    };
}

test('availability checks never create an ad or throw in an ordinary browser', () => {
    const browser = setup({ noSdk: true });
    assert.equal(browser.api.rewardedAvailable(), false);
    browser.reward(); assert.deepEqual(browser.results, ['unavailable']);
    const sdk = setup();
    assert.equal(sdk.api.rewardedAvailable(), true);
    assert.equal(sdk.ads.length, 0);
    sdk.context.cinderAdConfig.rewardUnit = '   ';
    assert.equal(sdk.api.rewardedAvailable(), false);
});

test('explicit completed video rewards exactly once despite duplicate SDK events', async () => {
    const t = setup(); t.reward(); await flush();
    t.ads[0].close({ isEnded: true });
    t.ads[0].close({ isEnded: true }); t.ads[0].error({ errno: 1 });
    assert.deepEqual(t.results, ['ended']);
    assert.equal(t.timers.size, 0);
    assert.equal(t.ads[0].destroyed, true);
});

test('early close, missing result, and nonboolean completion never reward', async () => {
    for (const result of [undefined, {}, { isEnded: false }, { isEnded: 'true' }]) {
        const t = setup(); t.reward(); await flush(); t.ads[0].close(result);
        assert.deepEqual(t.results, ['closed']);
    }
});

test('synchronous SDK exceptions and rejected loads release the request', async () => {
    const init = setup({ createThrows: true }); init.reward();
    assert.deepEqual(init.results, ['failed']);
    const load = setup({ load: () => Promise.reject(new Error('no fill')) });
    load.reward(); await flush();
    assert.deepEqual(load.results, ['failed']);
    load.reward(); await flush();
    assert.deepEqual(load.results, ['failed', 'failed']);
});

test('onError without a rejected Promise settles and stale callbacks cannot reward another request', async () => {
    const t = setup(); t.reward(); await flush(); const stale = t.ads[0];
    stale.error({ errno: 1 }); t.reward(); await flush(); stale.close({ isEnded: true });
    assert.deepEqual(t.results, ['failed']);
    t.ads[1].close({ isEnded: true });
    assert.deepEqual(t.results, ['failed', 'ended']);
});

test('hanging loads and missing close callbacks time out without rewards', async () => {
    const load = setup({ load: () => new Promise(() => {}) });
    load.reward(); load.timeout(); assert.deepEqual(load.results, ['timeout']);
    const play = setup(); play.reward(); await flush(); play.timeout();
    assert.deepEqual(play.results, ['timeout']);
});

test('one advertisement at a time and interstitials respect two-minute spacing', async () => {
    const t = setup(); t.reward();
    t.api.showInterstitial(v => t.results.push(v));
    assert.deepEqual(t.results, ['busy']);
    await flush(); t.ads[0].close({ isEnded: false });
    t.api.showInterstitial(v => t.results.push(v)); await flush(); t.ads[1].close();
    t.api.showInterstitial(v => t.results.push(v));
    assert.equal(t.results.at(-1), 'cooldown');
    t.advance(120001); t.api.showInterstitial(v => t.results.push(v)); await flush();
    assert.equal(t.ads.length, 3); t.ads[2].close();
});

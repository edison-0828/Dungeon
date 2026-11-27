const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const source = fs.readFileSync(path.join(__dirname, '../cloud/tap-cloud.js'), 'utf8');
const flush = () => new Promise(resolve => setImmediate(resolve));
function payload(value = 1) {
    return JSON.stringify({ format: 'cinder-vault-save', schema: 1, version: 901,
        savedAt: 1000000 + value, files: { 'badges.dat': 'e30=' } });
}
function setup(options = {}) {
    let time = 1000000, id = 0;
    const timers = new Map(), local = options.local || new Map(), files = new Map();
    const calls = [], archives = options.archives || [];
    let failList = false, uncertain = false, failWrite = false;
    const cloud = {
        getArchiveList(o) { calls.push('list'); if (failList) o.fail({ errno: 1 }); else o.success({ saves: archives.map(a => ({ ...a })) }); },
        createArchive(o) {
            calls.push('create');
            const a = { uuid: 'uuid1', fileId: 'file1', ...o.archiveMetaData, data: files.get(o.archiveFilePath) };
            archives.push(a);
            if (uncertain) o.fail({ errno: 2 }); else o.success({ uuid: a.uuid, fileId: a.fileId });
        },
        updateArchive(o) {
            calls.push('update'); const a = archives.find(a => a.uuid === o.archiveUUID);
            if (!a) return o.fail({ errno: 400002 });
            a.fileId += 'u'; Object.assign(a, o.archiveMetaData); a.data = files.get(o.archiveFilePath);
            o.success({ uuid: a.uuid, fileId: a.fileId });
        },
        getArchiveData(o) {
            calls.push('download'); const a = archives.find(a => a.uuid === o.archiveUUID && a.fileId === o.archiveFileId);
            if (!a) return o.fail({ errno: 400002 });
            files.set(o.targetFilePath, a.data); o.success({ filePath: o.targetFilePath });
        }
    };
    const sdk = { env: { USER_DATA_PATH: 'tapfile://usr' }, getCloudSaveManager: () => cloud,
        getFileSystemManager: () => ({
            writeFile(o) { calls.push('write'); if (failWrite) o.fail({ errno: 1300202 }); else { files.set(o.filePath, o.data); o.success({}); } },
            readFile(o) { calls.push('read'); o.success({ data: files.get(o.filePath) }); }
        })
    };
    const context = { Promise, TextEncoder, console,
        Date: class extends Date { static now() { return time; } },
        setTimeout(fn, delay) { timers.set(++id, { fn, at: time + delay }); return id; },
        clearTimeout(id) { timers.delete(id); },
        localStorage: { getItem(k) { return local.get(k) || null; }, setItem(k, v) { local.set(k, v); } },
        location: { reload() {} }
    };
    if (!options.noSdk) context.tap = sdk;
    vm.runInNewContext(source, context);
    return { api: context.cinderCloud, archives, files, calls, timers, local, sdk,
        advance(ms) { time += ms; },
        async tick(ms) {
            time += ms;
            const due = [...timers.entries()].filter(([, t]) => t.at <= time);
            for (const [key, timer] of due) { if (timers.delete(key)) timer.fn(); }
            await flush();
        },
        failList(value) { failList = value; }, uncertain(value) { uncertain = value; }, failWrite(value) { failWrite = value; },
        invoke(method, ...args) { return new Promise((resolve, reject) => context.cinderCloud[method](...args, resolve, reject)); }
    };
}

test('ordinary browsers gracefully keep local play available', async () => {
    const t = setup({ noSdk: true });
    assert.equal(t.api.available(), false);
    await assert.rejects(t.invoke('describe'), e => e === 'unavailable');
    assert.equal(t.calls.length, 0);
});

test('first upload creates one archive; subsequent uploads update its UUID', async () => {
    const t = setup(); const initial = JSON.parse(await t.invoke('describe'));
    assert.equal(initial.token, 'none');
    await t.invoke('upload', payload(), initial.token);
    assert.equal(t.archives.length, 1); assert.equal(t.api.automatic(), true);
    t.advance(65000);
    const info = JSON.parse(await t.invoke('describe'));
    await t.invoke('upload', payload(2), info.token);
    assert.equal(t.archives.length, 1);
    assert.equal(t.archives[0].uuid, 'uuid1');
    assert.equal(t.archives[0].data, payload(2));
});

test('manual overwrite checks the confirmed file ID again', async () => {
    const t = setup(); await t.invoke('upload', payload(), 'none'); t.advance(65000);
    const info = JSON.parse(await t.invoke('describe')); t.archives[0].fileId = 'other-device';
    await assert.rejects(t.invoke('upload', payload(2), info.token), e => e === 'conflict');
    assert.equal(t.calls.filter(c => c === 'update').length, 0);
});

test('listing failure and duplicate archive names never become a new blank cloud profile', async () => {
    const t = setup(); t.failList(true);
    await assert.rejects(t.invoke('upload', payload(), 'none'), e => e === 'failed');
    assert.equal(t.calls.includes('create'), false);
    t.failList(false); t.archives.push({ name: 'cinder_vault_profile_v1' }, { name: 'cinder_vault_profile_v1' });
    await assert.rejects(t.invoke('describe'), e => e === 'conflict');
});

test('upload limit persists across page reloads and does not block local queued progress', async () => {
    const t = setup(); await t.invoke('upload', payload(), 'none');
    const reloaded = setup({ local: t.local, archives: t.archives });
    await assert.rejects(reloaded.invoke('upload', payload(2), JSON.stringify(['uuid1', 'file1'])), e => e === 'cooldown');
    reloaded.api.queue(payload(2)); reloaded.api.queue(payload(3));
    await reloaded.tick(64000); assert.equal(reloaded.calls.includes('update'), false);
    await reloaded.tick(1000); assert.equal(reloaded.archives[0].data, payload(3));
});

test('automatic backup stops on device conflict and on account change', async () => {
    const t = setup(); await t.invoke('upload', payload(), 'none');
    t.archives[0].fileId = 'other-device'; t.api.queue(payload(2)); await t.tick(65000);
    assert.equal(t.api.automatic(), false); assert.equal(t.api.error(), 'conflict');
    assert.equal(t.calls.includes('update'), false);
    const other = setup({ local: t.local }); other.api.setAutomatic(true); other.api.queue(payload(3)); await other.tick(65000);
    assert.equal(other.calls.includes('create'), false); assert.equal(other.api.automatic(), false);
});

test('ambiguous create failures disable automatic retries, preserving server data', async () => {
    const t = setup(); t.uncertain(true);
    await assert.rejects(t.invoke('upload', payload(), 'none'));
    assert.equal(t.archives.length, 1); assert.equal(t.api.automatic(), false);
    t.api.queue(payload(2)); await t.tick(300000);
    assert.equal(t.calls.filter(c => c === 'create').length, 1);
});

test('file-system failures cannot upload an empty or stale file', async () => {
    const t = setup(); t.failWrite(true);
    await assert.rejects(t.invoke('upload', payload(), 'none'));
    assert.equal(t.calls.includes('create'), false);
});

test('download retrieves the confirmed revision and only acknowledges after local restore', async () => {
    const t = setup(); await t.invoke('upload', payload(), 'none'); t.api.setAutomatic(false);
    const info = JSON.parse(await t.invoke('describe'));
    assert.equal(await t.invoke('download', info.token), payload());
    assert.equal(t.api.automatic(), false);
    t.api.restored(info.token); assert.equal(t.api.automatic(), true);
    t.archives[0].fileId = 'newer';
    await assert.rejects(t.invoke('download', info.token), e => e === 'conflict');
});

test('invalid downloaded profile is rejected, and disabling auto cancels queued uploads', async () => {
    const t = setup(); await t.invoke('upload', payload(), 'none');
    t.archives[0].data = '{broken';
    const info = JSON.parse(await t.invoke('describe'));
    await assert.rejects(t.invoke('download', info.token), e => e === 'invalid');
    t.api.queue(payload(2)); t.api.setAutomatic(false); await t.tick(65000);
    assert.equal(t.calls.includes('update'), false);
});

test('cloud requests time out and release the operation lock', async () => {
    const t = setup();
    const manager = t.sdk.getCloudSaveManager();
    const original = manager.getArchiveList;
    manager.getArchiveList = () => {};
    const rejected = assert.rejects(t.invoke('describe'), e => e === 'timeout');
    await flush(); await t.tick(120001); await rejected;
    manager.getArchiveList = original;
    const info = JSON.parse(await t.invoke('describe'));
    assert.equal(info.exists, false);
});

test('SDK Promise plus callback completion does not create duplicate uploads', async () => {
    const t = setup();
    const manager = t.sdk.getCloudSaveManager();
    const original = manager.createArchive;
    manager.createArchive = o => { original(o); return Promise.resolve({ uuid: 'late', fileId: 'late' }); };
    await t.invoke('upload', payload(), 'none');
    assert.equal(t.calls.filter(c => c === 'create').length, 1);
    const baseline = JSON.parse(t.local.get('cindervault.tapcloud.v1'));
    assert.equal(baseline.token, JSON.stringify(['uuid1', 'file1']));
});

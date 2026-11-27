(function (root) {
    'use strict';
    var ARCHIVE = 'cinder_vault_profile_v1';
    var CONTROL = 'cindervault.tapcloud.v1';
    var INTERVAL = 65000;
    var MAX_BYTES = 10 * 1024 * 1024;
    var busy = false, timer = null, pending = null, lastError = '';
    var control = { token: '', enabled: false, attemptedAt: 0 };
    try {
        var stored = JSON.parse(root.localStorage.getItem(CONTROL) || 'null');
        if (stored && typeof stored.token === 'string') {
            control.token = stored.token;
            control.enabled = stored.enabled === true && !!stored.token;
            control.attemptedAt = Number(stored.attemptedAt) || 0;
        }
    } catch (ignored) {}

    function api() {
        if (root.tap) return root.tap;
        if (typeof tap !== 'undefined') return tap;
        if (typeof GameGlobal !== 'undefined') return GameGlobal.tap;
        return null;
    }
    function available() {
        var sdk = api();
        return !!(sdk && sdk.env && sdk.env.USER_DATA_PATH &&
            typeof sdk.getCloudSaveManager === 'function' && typeof sdk.getFileSystemManager === 'function');
    }
    function persist() {
        try { root.localStorage.setItem(CONTROL, JSON.stringify(control)); } catch (ignored) {}
    }
    function failure(code) { var error = new Error(code); error.code = code; return error; }
    function errorCode(error) {
        if (error && error.code) return error.code;
        if (error && Number(error.errno) === 400001) return 'cooldown';
        return 'failed';
    }
    // FileSystemManager is callback-only; CloudSaveManager can also return a Promise.
    function call(target, method, options) {
        return new Promise(function (resolve, reject) {
            var settled = false;
            var timeout = setTimeout(function () { finish(false, failure('timeout')); }, 120000);
            function finish(ok, value) {
                if (settled) return;
                settled = true;
                clearTimeout(timeout);
                if (ok) resolve(value); else reject(value);
            }
            options.success = function (value) { finish(true, value); };
            options.fail = function (value) { finish(false, value); };
            try {
                var result = target[method](options);
                if (result && typeof result.then === 'function') result.then(options.success, options.fail);
            } catch (error) { finish(false, error); }
        });
    }
    function token(archive) {
        if (!archive) return 'none';
        if (!archive.uuid || !archive.fileId) throw failure('invalid');
        return JSON.stringify([archive.uuid, archive.fileId]);
    }
    async function find(cloud) {
        var result = await call(cloud, 'getArchiveList', {});
        if (!result || !Array.isArray(result.saves)) throw failure('invalid');
        var matches = result.saves.filter(function (save) { return save.name === ARCHIVE; });
        // Never choose an arbitrary archive if earlier clients created duplicates.
        if (matches.length > 1) throw failure('conflict');
        return matches[0] || null;
    }
    function validate(text) {
        if (typeof text !== 'string' || !text || text.length > MAX_BYTES) throw failure('invalid');
        var payload;
        try { payload = JSON.parse(text); } catch (error) { throw failure('invalid'); }
        if (payload.format !== 'cinder-vault-save' || payload.schema !== 1 ||
            !payload.files || typeof payload.files !== 'object' || Array.isArray(payload.files)) throw failure('invalid');
        // The Java writer emits ASCII, but validate the actual UTF-8 size for downloaded data.
        if (new TextEncoder().encode(text).length > MAX_BYTES) throw failure('too_large');
        return payload;
    }
    function run(work, ok, err) {
        if (!available()) { err('unavailable'); return; }
        if (busy) { err('busy'); return; }
        busy = true;
        Promise.resolve().then(work).then(function (result) {
            busy = false;
            lastError = '';
            ok(result);
        }, function (error) {
            busy = false;
            lastError = errorCode(error);
            if (lastError === 'conflict') { control.enabled = false; persist(); }
            err(lastError);
        }).finally(schedule);
    }
    function describe(ok, err) {
        run(async function () {
            var archive = await find(api().getCloudSaveManager());
            return JSON.stringify({ exists: !!archive, token: token(archive),
                summary: archive ? String(archive.summary || '') : '', automatic: control.enabled, warning: lastError });
        }, ok, err);
    }
    async function upload(text, expected) {
        var payload = validate(text);
        if (Date.now() - control.attemptedAt < INTERVAL) throw failure('cooldown');
        var sdk = api(), cloud = sdk.getCloudSaveManager(), fs = sdk.getFileSystemManager();
        var archive = await find(cloud);
        if (token(archive) !== expected) throw failure('conflict');
        var path = sdk.env.USER_DATA_PATH + '/cinder_vault_upload.json';
        await call(fs, 'writeFile', { filePath: path, data: text, encoding: 'utf8' });
        var options = {
            archiveMetaData: { name: ARCHIVE, summary: 'Cinder Vault / ' + new Date(payload.savedAt).toISOString(),
                extra: JSON.stringify({ schema: 1, version: payload.version, savedAt: payload.savedAt }) },
            archiveFilePath: path
        };
        if (archive) options.archiveUUID = archive.uuid;
        control.attemptedAt = Date.now();
        persist();
        var result;
        try {
            result = await call(cloud, archive ? 'updateArchive' : 'createArchive', options);
            control.token = token(result);
        } catch (error) {
            // A lost response can mean the server saved it. Require a fresh explicit
            // inspection/confirmation instead of retrying an ambiguous mutation.
            control.enabled = false;
            persist();
            throw error;
        }
        control.enabled = true;
        persist();
        if (pending === text) pending = null;
        return 'saved';
    }
    function uploadManual(text, expected, ok, err) {
        if (!busy) {
            // The manual snapshot includes every save queued before this click.
            pending = null;
            clearTimeout(timer); timer = null;
        }
        run(function () { return upload(text, expected); }, ok, err);
    }
    function download(expected, ok, err) {
        run(async function () {
            control.enabled = false;
            pending = null;
            clearTimeout(timer); timer = null;
            persist();
            var sdk = api(), cloud = sdk.getCloudSaveManager();
            var archive = await find(cloud);
            if (!archive) throw failure('empty');
            if (token(archive) !== expected) throw failure('conflict');
            var downloaded = await call(cloud, 'getArchiveData', {
                archiveUUID: archive.uuid, archiveFileId: archive.fileId,
                targetFilePath: sdk.env.USER_DATA_PATH + '/cinder_vault_download.json'
            });
            var file = await call(sdk.getFileSystemManager(), 'readFile', { filePath: downloaded.filePath, encoding: 'utf8' });
            validate(file.data);
            return file.data;
        }, ok, err);
    }
    function schedule() {
        if (timer || busy || !pending || !control.enabled || !control.token || !available()) return;
        timer = setTimeout(function () {
            timer = null;
            if (!control.enabled || !pending) return;
            run(function () { return upload(pending, control.token); }, function () {}, function (code) {
                // Conflicting devices must not continuously retry or overwrite one another.
                if (code !== 'cooldown' && code !== 'busy') { control.enabled = false; persist(); }
            });
        }, Math.max(5000, INTERVAL - (Date.now() - control.attemptedAt)));
    }
    root.cinderCloud = {
        available: available,
        describe: describe,
        upload: uploadManual,
        download: download,
        queue: function (text) { if (!control.enabled) return; pending = text; schedule(); },
        automatic: function () { return control.enabled; },
        error: function () { return lastError; },
        setAutomatic: function (enabled) {
            control.enabled = enabled === true && !!control.token;
            persist();
            if (!control.enabled) { clearTimeout(timer); timer = null; } else schedule();
        },
        restored: function (expected) {
            pending = null;
            clearTimeout(timer); timer = null;
            control.token = expected;
            control.enabled = true;
            persist();
        },
        reload: function () { root.location.reload(); }
    };
})(typeof window !== 'undefined' ? window : globalThis);

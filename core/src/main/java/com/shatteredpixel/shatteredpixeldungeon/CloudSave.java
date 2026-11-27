package com.shatteredpixel.shatteredpixeldungeon;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.Base64Coder;
import com.shatteredpixel.shatteredpixeldungeon.scenes.GameScene;
import com.watabou.noosa.Game;
import com.watabou.utils.Bundle;
import com.watabou.utils.FileUtils;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/** A portable save profile. Preferences, wallet credentials and device settings stay local. */
public final class CloudSave {
	private static final int MAX_SIZE = 10 * 1024 * 1024;
	private static final int MAX_FILES = 512;
	private static final String BACKUP = "cloud-restore-backup.json";
	private static final String PENDING = "cloud-restore-pending.json";
	private static final String[] GLOBAL_FILES = {"badges.dat", "journal.dat", "rankings.dat", "bones.dat"};
	private static boolean restoring;

	private CloudSave() {}

	public static boolean hasBackup() { return FileUtils.fileExists(BACKUP); }
	public static String backup() { return FileUtils.getFileHandle(BACKUP).readString("UTF-8"); }

	public static String snapshot() throws IOException {
		return encode(currentFiles());
	}

	private static String encode(Map<String, byte[]> files) throws IOException {
		try {
			JSONObject entries = new JSONObject();
			for (Map.Entry<String, byte[]> entry : files.entrySet()) {
				entries.put(entry.getKey(), new String(Base64Coder.encode(entry.getValue())));
			}
			String json = new JSONObject().put("format", "cinder-vault-save").put("schema", 1)
					.put("version", Game.versionCode).put("savedAt", System.currentTimeMillis()).put("files", entries).toString();
			if (json.getBytes(StandardCharsets.UTF_8).length > MAX_SIZE) throw new IOException("too_large");
			return json;
		} catch (IOException e) {
			throw e;
		} catch (Exception e) {
			throw new IOException("invalid", e);
		}
	}

	private static LinkedHashMap<String, byte[]> currentFiles() {
		LinkedHashMap<String, byte[]> files = new LinkedHashMap<>();
		for (String name : GLOBAL_FILES) add(files, name);
		for (int slot = 1; slot <= GamesInProgress.MAX_SLOTS; slot++) {
			if (!GamesInProgress.gameExists(slot)) continue;
			String folder = GamesInProgress.gameFolder(slot);
			for (String file : FileUtils.filesInDir(folder)) {
				String path = folder + "/" + file;
				if (allowed(path)) add(files, path);
			}
		}
		return files;
	}

	private static void add(Map<String, byte[]> files, String name) {
		if (FileUtils.fileLength(name) > 1) files.put(name, FileUtils.getFileHandle(name).readBytes());
	}

	private static boolean allowed(String path) {
		for (String name : GLOBAL_FILES) if (name.equals(path)) return true;
		return path.matches("game[1-" + GamesInProgress.MAX_SLOTS + "]/(game|depth[0-9]+(-branch[0-9]+)?)\\.dat");
	}

	private static LinkedHashMap<String, byte[]> decode(String json) throws IOException {
		try {
			if (json == null || json.getBytes(StandardCharsets.UTF_8).length > MAX_SIZE) throw new IOException("invalid");
			JSONObject profile = new JSONObject(json);
			if (!"cinder-vault-save".equals(profile.getString("format")) || profile.getInt("schema") != 1
					|| profile.getInt("version") > Game.versionCode) throw new IOException("invalid");
			JSONObject entries = profile.getJSONObject("files");
			if (entries.length() > MAX_FILES) throw new IOException("invalid");
			LinkedHashMap<String, byte[]> files = new LinkedHashMap<>();
			Iterator<String> names = entries.keys();
			while (names.hasNext()) {
				String name = names.next();
				if (!allowed(name)) throw new IOException("invalid");
				byte[] data = Base64Coder.decode(entries.getString(name));
				if (data.length < 2) throw new IOException("invalid");
				// Validate every file before touching any local save. No game objects are instantiated.
				Bundle bundle = Bundle.read(new ByteArrayInputStream(data));
				if (name.endsWith("/game.dat") && (!bundle.contains("hero") || !bundle.contains("version")
						|| bundle.getInt("version") > Game.versionCode)) throw new IOException("invalid");
				if (name.contains("/depth") && !bundle.contains("level")) throw new IOException("invalid");
				files.put(name, data);
			}
			for (String path : files.keySet()) {
				if (path.startsWith("game") && !files.containsKey(path.substring(0, path.indexOf('/')) + "/game.dat")) {
					throw new IOException("invalid");
				}
			}
			return files;
		} catch (IOException e) {
			throw e;
		} catch (Exception e) {
			throw new IOException("invalid", e);
		}
	}

	/** Restoring is restricted to menus so a live hero can never overwrite the restored files. */
	public static void restore(String json) throws IOException {
		if (Game.scene() instanceof GameScene || restoring) throw new IOException("in_game");
		Map<String, byte[]> incoming = decode(json);
		String previous = snapshot();
		restoring = true;
		try {
			FileUtils.getFileHandle(BACKUP).writeString(previous, false, "UTF-8");
			FileUtils.getFileHandle(PENDING).writeString(previous, false, "UTF-8");
			try {
				replace(incoming);
			} catch (Exception failure) {
				replace(decode(previous));
				// A completed rollback must not undo later gameplay on the next launch.
				if (!FileUtils.deleteFile(PENDING)) throw new IOException("restore_failed", failure);
				throw new IOException("restore_failed", failure);
			}
			if (!FileUtils.deleteFile(PENDING)) throw new IOException("restore_failed");
			SPDSettings.intro(false);
			SPDSettings.version(Game.versionCode);
		} catch (IOException e) {
			throw e;
		} catch (Exception e) {
			throw new IOException("restore_failed", e);
		} finally {
			restoring = false;
		}
	}

	private static void replace(Map<String, byte[]> files) throws IOException {
		// Enumerate all owned save paths, including abandoned floor files, to preserve deletions.
		LinkedHashMap<String, byte[]> old = currentFiles();
		for (int slot = 1; slot <= GamesInProgress.MAX_SLOTS; slot++) {
			String folder = GamesInProgress.gameFolder(slot);
			for (String name : FileUtils.filesInDir(folder)) {
				String path = folder + "/" + name;
				if (allowed(path)) old.put(path, null);
			}
		}
		for (String path : old.keySet()) {
			if (!files.containsKey(path) && !FileUtils.deleteFile(path)) throw new IOException("restore_failed");
		}
		for (Map.Entry<String, byte[]> entry : files.entrySet()) {
			FileHandle target = FileUtils.getFileHandle(entry.getKey());
			FileHandle temp = FileUtils.getFileHandle(entry.getKey() + ".cloudtmp");
			temp.writeBytes(entry.getValue(), false);
			temp.moveTo(target);
		}
	}

	/** A crash during replacement is rolled back before WelcomeScene reads any progress. */
	public static void recoverInterruptedRestore() throws IOException {
		if (!FileUtils.fileExists(PENDING)) return;
		replace(decode(FileUtils.getFileHandle(PENDING).readString("UTF-8")));
		if (!FileUtils.deleteFile(PENDING)) throw new IOException("restore_failed");
	}

	public static void changed() {
		if (restoring || Game.platform == null || !Game.platform.supportsCloudSave() || !Game.platform.cloudSaveAutomatic()) return;
		try {
			Game.platform.cloudSaveChanged(snapshot());
		} catch (Exception error) {
			// Cloud failure must never interrupt a successful local save.
			Game.reportException(error);
		}
	}
}

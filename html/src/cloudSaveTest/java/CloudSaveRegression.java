import com.badlogic.gdx.Files;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.GdxRuntimeException;
import com.shatteredpixel.shatteredpixeldungeon.CloudSave;
import com.watabou.noosa.Game;
import com.watabou.utils.FileUtils;
import com.watabou.utils.GameSettings;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/** Standalone filesystem regression checks, with no graphics or real player saves. */
public final class CloudSaveRegression {
    private static boolean failNextWrite;
    private static int assertions;

    public static void main(String[] args) throws Exception {
        Path sandbox = java.nio.file.Files.createTempDirectory("cinder-cloud-save-test-");
        File assets = new File(args.length > 0 ? args[0] : "../core/src/main/assets");
        Gdx.files = (Files) Proxy.newProxyInstance(Files.class.getClassLoader(), new Class[]{Files.class}, (proxy, method, values) -> {
            if (method.getName().equals("local")) return new FaultHandle(sandbox.resolve((String) values[0]).toFile());
            if (method.getName().equals("internal")) return new FileHandle(new File(assets, (String) values[0]));
            throw new UnsupportedOperationException(method.getName());
        });
        Map<String, Object> preferences = new HashMap<>();
        GameSettings.set((Preferences) Proxy.newProxyInstance(Preferences.class.getClassLoader(), new Class[]{Preferences.class}, (proxy, method, values) -> {
            if (method.getName().startsWith("put")) { preferences.put((String) values[0], values[1]); return proxy; }
            if (method.getName().equals("flush")) return null;
            if (method.getName().equals("contains")) return preferences.containsKey(values[0]);
            if (method.getName().startsWith("get") && values != null && values.length == 2) {
                return preferences.getOrDefault(values[0], values[1]);
            }
            throw new UnsupportedOperationException(method.getName());
        }));
        FileUtils.setDefaultFileProperties(Files.FileType.Local, "");
        Game.versionCode = 901;
        new Game(null, null);

        write("game1/game.dat", "{\"version\":901,\"hero\":{},\"marker\":\"old\"}");
        write("game1/depth1.dat", "{\"level\":{},\"marker\":\"old\"}");
        write("badges.dat", "{\"old\":true}");
        write("settings.xml", "local-wallet-secret");
        write("game1/game.dat.spdtmp", "ignored-temp");
        String original = CloudSave.snapshot();
        JSONObject files = new JSONObject(original).getJSONObject("files");
        check(files.length() == 3, "only live saves and global progress are exported");
        check(!files.has("settings.xml"), "credentials and device settings never leave the device");

        JSONObject incoming = new JSONObject(original);
        incoming.getJSONObject("files").remove("game1/depth1.dat");
        incoming.getJSONObject("files").put("game1/game.dat", encode("{\"version\":901,\"hero\":{},\"marker\":\"new\"}"));
        CloudSave.restore(incoming.toString());
        check(read("game1/game.dat").contains("new"), "restore replaces current progress");
        check(!FileUtils.fileExists("game1/depth1.dat"), "missing floor files remain deleted");
        check(read("settings.xml").equals("local-wallet-secret"), "local credentials are preserved");
        check(CloudSave.hasBackup(), "a usable pre-restore backup is retained");
        CloudSave.restore(CloudSave.backup());
        check(read("game1/game.dat").contains("old"), "undo restores the old run");
        check(FileUtils.fileExists("game1/depth1.dat"), "undo restores all floor files");

        String beforeInvalid = read("game1/game.dat");
        JSONObject traversal = new JSONObject(original);
        traversal.getJSONObject("files").put("../settings.xml", encode("{}"));
        rejects(traversal.toString(), "path traversal is rejected");
        JSONObject broken = new JSONObject(original);
        broken.getJSONObject("files").put("badges.dat", encode("{broken"));
        rejects(broken.toString(), "damaged save bundles are rejected before any write");
        JSONObject future = new JSONObject(original).put("version", 999999);
        rejects(future.toString(), "future-version profiles cannot overwrite current saves");
        JSONObject orphan = new JSONObject(original);
        orphan.getJSONObject("files").remove("game1/game.dat");
        rejects(orphan.toString(), "orphan floor files cannot resurrect an incomplete run");
        JSONObject invalidHero = new JSONObject(original);
        invalidHero.getJSONObject("files").put("game1/game.dat", encode("{}"));
        rejects(invalidHero.toString(), "game files must contain a hero and version");
        check(read("game1/game.dat").equals(beforeInvalid), "all invalid restores leave local progress intact");

        failNextWrite = true;
        rejects(incoming.toString(), "a write failure triggers rollback");
        check(read("game1/game.dat").contains("old"), "rollback restores the original game");
        check(FileUtils.fileExists("game1/depth1.dat"), "rollback recovers files deleted earlier in the failed transaction");
        check(!FileUtils.fileExists("cloud-restore-pending.json"), "successful rollback cannot undo later gameplay on restart");
        CloudSave.recoverInterruptedRestore();
        check(!FileUtils.fileExists("cloud-restore-pending.json"), "startup recovery completes the transaction safely");

        write("cloud-restore-pending.json", original);
        write("game1/game.dat", "{\"version\":901,\"hero\":{},\"marker\":\"partial\"}");
        write("game2/game.dat", "{\"version\":901,\"hero\":{}}");
        CloudSave.recoverInterruptedRestore();
        check(read("game1/game.dat").contains("old"), "startup repairs a crash in the middle of replacement");
        check(!FileUtils.fileExists("game2/game.dat"), "startup recovery removes partial new runs");
        System.out.println("CloudSave filesystem checks passed: " + assertions);
    }

    private static String encode(String text) { return Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)); }
    private static void write(String file, String text) { FileUtils.getFileHandle(file).writeString(text, false, "UTF-8"); }
    private static String read(String file) { return FileUtils.getFileHandle(file).readString("UTF-8"); }
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
        assertions++;
    }
    private static void rejects(String profile, String message) throws Exception {
        try { CloudSave.restore(profile); } catch (IOException expected) { assertions++; return; }
        throw new AssertionError(message);
    }
    private static final class FaultHandle extends FileHandle {
        FaultHandle(File file) { super(file); }
        @Override public void writeBytes(byte[] bytes, boolean append) {
            if (failNextWrite && path().endsWith("game.dat.cloudtmp")) {
                failNextWrite = false;
                throw new GdxRuntimeException("simulated disk failure");
            }
            super.writeBytes(bytes, append);
        }
    }
}

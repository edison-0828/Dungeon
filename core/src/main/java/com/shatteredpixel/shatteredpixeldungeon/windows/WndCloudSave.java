package com.shatteredpixel.shatteredpixeldungeon.windows;

import com.shatteredpixel.shatteredpixeldungeon.Badges;
import com.shatteredpixel.shatteredpixeldungeon.CloudSave;
import com.shatteredpixel.shatteredpixeldungeon.Dungeon;
import com.shatteredpixel.shatteredpixeldungeon.journal.Journal;
import com.shatteredpixel.shatteredpixeldungeon.messages.Messages;
import com.shatteredpixel.shatteredpixeldungeon.scenes.GameScene;
import com.shatteredpixel.shatteredpixeldungeon.scenes.PixelScene;
import com.shatteredpixel.shatteredpixeldungeon.ui.CheckBox;
import com.shatteredpixel.shatteredpixeldungeon.ui.RedButton;
import com.shatteredpixel.shatteredpixeldungeon.ui.RenderedTextBlock;
import com.shatteredpixel.shatteredpixeldungeon.ui.Window;
import com.watabou.noosa.Game;
import com.watabou.utils.PlatformSupport;
import org.json.JSONObject;

public class WndCloudSave extends Window {
	private static final int WIDTH = 140;
	private final RenderedTextBlock status;
	private final RedButton upload, download, refresh;
	private final CheckBox automatic;
	private final RedButton undo;
	private boolean busy;
	private String expected;
	private boolean exists;

	public WndCloudSave() {
		RenderedTextBlock title = PixelScene.renderTextBlock(Messages.get(this, "title"), 9);
		title.hardlight(TITLE_COLOR);
		title.setPos(0, 0);
		add(title);
		RenderedTextBlock description = PixelScene.renderTextBlock(Messages.get(this, "desc"), 6);
		description.maxWidth(WIDTH);
		description.setPos(0, title.bottom() + 4);
		add(description);
		status = PixelScene.renderTextBlock(6);
		status.maxWidth(WIDTH);
		status.setPos(0, description.bottom() + 4);
		add(status);
		upload = new RedButton(Messages.get(this, "upload")) {
			@Override protected void onClick() { confirm(true); }
		};
		download = new RedButton(Messages.get(this, "download")) {
			@Override protected void onClick() { confirm(false); }
		};
		refresh = new RedButton(Messages.get(this, "refresh")) {
			@Override protected void onClick() { inspect(); }
		};
		automatic = new CheckBox(Messages.get(this, "automatic")) {
			@Override protected void onClick() {
				super.onClick();
				Game.platform.cloudSaveAutomatic(checked());
				checked(Game.platform.cloudSaveAutomatic());
			}
		};
		undo = new RedButton(Messages.get(this, "undo")) {
			@Override protected void onClick() {
				Game.scene().addToFront(new WndOptions(Messages.get(WndCloudSave.class, "undo"),
						Messages.get(WndCloudSave.class, "undo_confirm"), Messages.get(WndCloudSave.class, "continue"),
						Messages.get(WndCloudSave.class, "cancel")) {
					@Override protected void onSelect(int index) {
						if (index != 0) return;
						try {
							Game.platform.cloudSaveAutomatic(false);
							CloudSave.restore(CloudSave.backup());
							Game.platform.reloadAfterCloudRestore();
						} catch (Exception error) { failed("restore_failed"); }
					}
				});
			}
		};
		add(upload); add(download); add(automatic); add(refresh); add(undo);
		inspect();
	}

	private void message(String text) {
		status.text(text);
		float y = status.bottom() + 5;
		upload.setRect(0, y, WIDTH, 18);
		download.setRect(0, upload.bottom() + 2, WIDTH, 18);
		automatic.setRect(0, download.bottom() + 2, WIDTH, 18);
		refresh.setRect(0, automatic.bottom() + 2, WIDTH, 18);
		undo.visible = CloudSave.hasBackup();
		undo.setRect(0, refresh.bottom() + 2, WIDTH, 18);
		resize(WIDTH, (int)(undo.visible ? undo.bottom() : refresh.bottom()));
		controls();
	}

	private void controls() {
		upload.enable(!busy && expected != null);
		download.enable(!busy && exists && !(Game.scene() instanceof GameScene));
		refresh.enable(!busy);
		automatic.enable(!busy);
		automatic.checked(Game.platform.cloudSaveAutomatic());
		undo.enable(!busy && undo.visible && !(Game.scene() instanceof GameScene));
	}

	private void inspect() {
		busy = true;
		expected = null;
		message(Messages.get(this, "working"));
		Game.platform.inspectCloudSave(new PlatformSupport.CloudSaveListener() {
			@Override public void onSuccess(String data) {
				try {
					JSONObject info = new JSONObject(data);
					expected = info.getString("token");
					exists = info.getBoolean("exists");
					busy = false;
					String summary = exists ? info.optString("summary").replace('_', 'ˍ') : Messages.get(WndCloudSave.class, "empty");
					if ("conflict".equals(info.optString("warning"))) {
						summary += "\n\n" + Messages.get(WndCloudSave.class, "error_conflict");
					}
					message(summary + (Game.scene() instanceof GameScene ? "\n\n" + Messages.get(WndCloudSave.class, "menu_only") : ""));
				} catch (Exception error) { failed("invalid"); }
			}
			@Override public void onFailure(String reason) { failed(reason); }
		});
	}

	private void confirm(final boolean sending) {
		final String selected = expected;
		if (busy || selected == null) return;
		Game.scene().addToFront(new WndOptions(Messages.get(this, sending ? "upload" : "download"),
				Messages.get(this, sending ? "upload_confirm" : "download_confirm"),
				Messages.get(this, "continue"), Messages.get(this, "cancel")) {
			@Override protected void onSelect(int index) {
				if (index == 0) transfer(sending, selected);
			}
		});
	}

	private void transfer(final boolean sending, final String selected) {
		busy = true;
		message(Messages.get(this, "working"));
		PlatformSupport.CloudSaveListener listener = new PlatformSupport.CloudSaveListener() {
			@Override public void onSuccess(String data) {
				if (sending) {
					busy = false;
					expected = null; // Refresh before another overwrite, even after a successful upload.
					message(Messages.get(WndCloudSave.class, "saved"));
				} else {
					try {
						CloudSave.restore(data);
						Game.platform.cloudSaveRestored(selected);
						Game.platform.reloadAfterCloudRestore();
					} catch (Exception error) { failed(error.getMessage()); }
				}
			}
			@Override public void onFailure(String reason) { failed(reason); }
		};
		if (sending) {
			try {
				if (Game.scene() instanceof GameScene) Dungeon.saveAll();
				Badges.saveGlobal();
				Journal.saveGlobal();
				Game.platform.uploadCloudSave(CloudSave.snapshot(), selected, listener);
			} catch (Exception error) { failed(error.getMessage()); }
		} else Game.platform.downloadCloudSave(selected, listener);
	}

	private void failed(String reason) {
		busy = false;
		expected = null;
		String known = "unavailable|busy|cooldown|conflict|empty|invalid|too_large|timeout|in_game|restore_failed";
		if (reason == null || !("|" + known + "|").contains("|" + reason + "|")) reason = "failed";
		message(Messages.get(this, "error_" + reason));
	}

	@Override public void onBackPressed() { if (!busy) super.onBackPressed(); }
}

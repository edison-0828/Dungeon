/*
 * Pixel Dungeon
 * Copyright (C) 2012-2015 Oleg Dolya
 *
 * Shattered Pixel Dungeon
 * Copyright (C) 2014-2026 Evan Debenham
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>
 */

package com.watabou.utils;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.PixmapPacker;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.watabou.input.ControllerHandler;
import com.watabou.noosa.Game;

import java.util.HashMap;

public abstract class PlatformSupport {
	
	public abstract void updateDisplaySize();

	public boolean supportsFullScreen(){
		return true; //default
	}

	public static final int INSET_ALL = 3; //All insets, from hole punches to nav bars
	public static final int INSET_LRG = 2; //Only big insets, full size notches and nav bars
	public static final int INSET_BLK = 1; //only complete blocker assets like navbars

	public RectF getSafeInsets( int level ){
		return new RectF(
				Gdx.graphics.getSafeInsetLeft(),
				Gdx.graphics.getSafeInsetTop(),
				Gdx.graphics.getSafeInsetRight(),
				Gdx.graphics.getSafeInsetBottom()
		);
	}

	//returns a display cutout (if one is present) in device pixels, or empty if none is present
	public RectF getDisplayCutout(){
		return new RectF();
	}
	
	public abstract void updateSystemUI();

	public abstract boolean connectedToUnmeteredNetwork();

	public abstract boolean supportsVibration();

	public void vibrate( int millis ){
		if (ControllerHandler.isControllerConnected()) {
			ControllerHandler.vibrate(millis);
		} else {
			Gdx.input.vibrate( millis );
		}
	}

	public void setHonorSilentSwitch( boolean value ){
		//does nothing by default
	}

	public boolean openURI( String uri ){
		return Gdx.net.openURI( uri );
	}

	public static final class SolanaTip {
		public static final int SUBMITTED = 1;
		public static final int CANCELLED = 2;
		public static final int NO_WALLET = 3;
		public static final int FAILED = 4;
		public static final int NOT_CONFIGURED = 5;
		public static final int OFFLINE = 6;
		public static final int RECORD = 7;
		public static final int ALREADY = 8;
		public static final int CONNECTED = 9;
		public static final int DISCONNECTED = 10;
		public static final String SHORT = "short";
		public static final String UNCONFIRMED = "unconfirmed";
		// The wallet approved, but the purchase list could not be read.
		public static final String UNREAD = "unread";

		private SolanaTip() {}
	}

	public interface SolanaTipListener {
		void onResult( int kind, String detail );
	}

	public boolean supportsSolanaTips(){
		return false;
	}

	public boolean solanaTipsConfigured(){
		return false;
	}

	public boolean solanaNetworkAvailable(){
		return false;
	}

	public String solanaNetworkName(){
		return "";
	}

	public long[] solanaTipLamports(){
		return new long[0];
	}

	public String[] solanaWalletInstallUris(){
		return new String[0];
	}

	// Solana Mobile handsets open the built-in wallet. Other devices only show the address.
	public boolean solanaNativeDevice(){
		return false;
	}

	public String solanaTipRecipient(){
		return "";
	}

	public boolean requestSolanaTip( long lamports, SolanaTipListener listener ){
		return requestSolanaTransfer( lamports, null, listener );
	}

	// memo is written into the transfer. A later wallet connection can read it back.
	public boolean requestSolanaTransfer( long lamports, String memo, SolanaTipListener listener ){
		if (listener != null){
			listener.onResult( SolanaTip.FAILED, "" );
		}
		return false;
	}

	// Asks the wallet for its public key, then reads which pack memos that key already paid.
	public boolean requestSolanaPackRecord( SolanaTipListener listener ){
		return requestSolanaConnect( listener );
	}

	// Mobile Wallet Adapter authorize. The approval sheet must name this app.
	public boolean requestSolanaConnect( SolanaTipListener listener ){
		if (listener != null){
			listener.onResult( SolanaTip.FAILED, "" );
		}
		return false;
	}

	// Revokes the stored wallet authorization and clears the connected account.
	public boolean requestSolanaDisconnect( SolanaTipListener listener ){
		if (listener != null){
			listener.onResult( SolanaTip.FAILED, "" );
		}
		return false;
	}

	public interface RewardedAdListener {
		int REWARDED = 1;
		int CLOSED = 2;
		int UNAVAILABLE = 3;

		void onResult(int kind);
	}

	public interface InterstitialListener {
		void onFinished();
	}

	public interface CloudSaveListener {
		void onSuccess(String data);
		void onFailure(String reason);
	}

	public boolean supportsCloudSave() { return false; }
	public boolean cloudSaveAutomatic() { return false; }
	public void cloudSaveAutomatic(boolean enabled) {}
	public void inspectCloudSave(CloudSaveListener listener) { listener.onFailure("unavailable"); }
	public void uploadCloudSave(String data, String expected, CloudSaveListener listener) { listener.onFailure("unavailable"); }
	public void downloadCloudSave(String expected, CloudSaveListener listener) { listener.onFailure("unavailable"); }
	public void cloudSaveChanged(String data) {}
	public void cloudSaveRestored(String expected) {}
	public void reloadAfterCloudRestore() {}

	public boolean supportsRewardedAds() {
		return false;
	}

	public boolean supportsInterstitialAds() {
		return false;
	}

	public void showRewardedAd(RewardedAdListener listener) {
		if (listener != null) listener.onResult(RewardedAdListener.UNAVAILABLE);
	}

	public void showInterstitialAd(InterstitialListener listener) {
		if (listener != null) listener.onFinished();
	}

	public void setOnscreenKeyboardVisible(boolean value, boolean multiline){
		//by default ignore multiline
		Gdx.input.setOnscreenKeyboardVisible(value, Input.OnscreenKeyboardType.Default);
	}

	public interface TextEntryListener {
		void onTextChanged(String text);
		void onConfirm(String text);
	}

	private TextEntryListener textEntryListener;
	private int textEntryMax = -1;

	//Desktop and Android keep using the libGDX text field. Web overrides this
	//and must show its keyboard from the touch that opened it.
	public void openTextEntry(String initial, boolean multiline, int maxLength, TextEntryListener listener) {
		textEntryListener = listener;
		textEntryMax = maxLength;
	}

	public void closeTextEntry() {
		textEntryListener = null;
	}

	protected void onTextEntryChanged(String text) {
		deliverTextEntry(text, false);
	}

	protected void onTextEntryConfirmed(String text) {
		deliverTextEntry(text, true);
	}

	private void deliverTextEntry(String text, final boolean confirm) {
		final TextEntryListener listener = textEntryListener;
		if (listener == null) return;
		if (text == null) text = "";
		if (textEntryMax > 0 && text.length() > textEntryMax) {
			text = text.substring(0, textEntryMax);
		}
		final String value = text;
		Game.runOnRenderThread(new Callback() {
			@Override
			public void call() {
				if (textEntryListener != listener) return;
				if (confirm) textEntryListener = null;
				if (confirm) listener.onConfirm(value);
				else listener.onTextChanged(value);
			}
		});
	}

	//TODO should consider spinning this into its own class, rather than platform support getting ever bigger
	protected static HashMap<FreeTypeFontGenerator, HashMap<Integer, BitmapFont>> fonts;

	protected int pageSize;
	protected PixmapPacker packer;
	protected boolean systemfont;
	
	public abstract void setupFontGenerators(int pageSize, boolean systemFont );

	protected abstract FreeTypeFontGenerator getGeneratorForString( String input );

	public abstract String[] splitforTextBlock( String text, boolean multiline );

	public void resetGenerators(){
		resetGenerators( true );
	}

	public void resetGenerators( boolean setupAfter ){
		if (fonts != null) {
			for (FreeTypeFontGenerator generator : fonts.keySet()) {
				for (BitmapFont f : fonts.get(generator).values()) {
					f.dispose();
				}
				fonts.get(generator).clear();
				generator.dispose();
			}
			fonts.clear();
			if (packer != null) {
				for (PixmapPacker.Page p : packer.getPages()) {
					p.getTexture().dispose();
				}
				packer.dispose();
			}
			fonts = null;
		}
		if (setupAfter) setupFontGenerators(pageSize, systemfont);
	}

	public void reloadGenerators(){
		if (packer != null) {
			for (FreeTypeFontGenerator generator : fonts.keySet()) {
				for (BitmapFont f : fonts.get(generator).values()) {
					f.dispose();
				}
				fonts.get(generator).clear();
			}
			if (packer != null) {
				for (PixmapPacker.Page p : packer.getPages()) {
					p.getTexture().dispose();
				}
				packer.dispose();
			}
			packer = new PixmapPacker(pageSize, pageSize, Pixmap.Format.RGBA8888, 1, false);
		}
	}

	//flipped is needed because Shattered's graphics are y-down, while GDX graphics are y-up.
	//this is very confusing, I know.
	public BitmapFont getFont(int size, String text, boolean flipped, boolean border) {
		FreeTypeFontGenerator generator = getGeneratorForString(text);

		if (generator == null){
			return null;
		}

		int key = size;
		if (border) key += Short.MAX_VALUE; //surely we'll never have a size above 32k
		if (flipped) key = -key;
		if (!fonts.get(generator).containsKey(key)) {
			FreeTypeFontGenerator.FreeTypeFontParameter parameters = new FreeTypeFontGenerator.FreeTypeFontParameter();
			parameters.size = size;
			parameters.flip = flipped;
			if (border) {
				parameters.borderWidth = parameters.size / 10f;
			}
			if (size >= 20){
				parameters.renderCount = 2;
			} else {
				parameters.renderCount = 3;
			}
			parameters.hinting = FreeTypeFontGenerator.Hinting.None;
			parameters.spaceX = -(int) parameters.borderWidth;
			parameters.incremental = true;
			parameters.characters = "�";
			parameters.packer = packer;

			try {
				BitmapFont font = generator.generateFont(parameters);
				font.getData().missingGlyph = font.getData().getGlyph('�');
				fonts.get(generator).put(key, font);
			} catch ( Exception e ){
				Game.reportException(e);
				return null;
			}
		}

		return fonts.get(generator).get(key);
	}

}

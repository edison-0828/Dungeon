package com.shatteredpixel.shatteredpixeldungeon.html;

import org.teavm.jso.JSBody;
import org.teavm.jso.JSFunctor;
import org.teavm.jso.JSObject;

final class TapCloudBridge {
	private TapCloudBridge() {}

	@JSFunctor
	interface Callback extends JSObject { void accept(String value); }

	@JSBody(script = "return !!(window.cinderCloud && window.cinderCloud.available());")
	static native boolean available();

	@JSBody(script = "return !!(window.cinderCloud && window.cinderCloud.automatic());")
	static native boolean automatic();

	@JSBody(params = {"enabled"}, script = "if(window.cinderCloud) window.cinderCloud.setAutomatic(enabled);")
	static native void automatic(boolean enabled);

	@JSBody(params = {"ok", "err"}, script = "if(!window.cinderCloud){err('unavailable');return;} window.cinderCloud.describe(ok,err);")
	static native void inspect(Callback ok, Callback err);

	@JSBody(params = {"data", "expected", "ok", "err"}, script = "if(!window.cinderCloud){err('unavailable');return;} window.cinderCloud.upload(data,expected,ok,err);")
	static native void upload(String data, String expected, Callback ok, Callback err);

	@JSBody(params = {"expected", "ok", "err"}, script = "if(!window.cinderCloud){err('unavailable');return;} window.cinderCloud.download(expected,ok,err);")
	static native void download(String expected, Callback ok, Callback err);

	@JSBody(params = {"data"}, script = "if(window.cinderCloud) window.cinderCloud.queue(data);")
	static native void queue(String data);

	@JSBody(params = {"expected"}, script = "if(window.cinderCloud) window.cinderCloud.restored(expected);")
	static native void restored(String expected);

	@JSBody(script = "window.location.reload();")
	static native void reload();
}

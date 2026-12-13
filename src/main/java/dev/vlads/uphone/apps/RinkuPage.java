package dev.vlads.uphone.apps;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.keksuccino.rinku.Rinku;
import de.keksuccino.rinku.RinkuBrowser;
import de.keksuccino.rinku.binarydownload.RinkuDownloadListener;
import dev.vlads.uphone.UPhone;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.cef.CefClient;
import org.cef.browser.CefBrowser;
import org.cef.browser.CefDevToolsClient;
import org.cef.browser.CefFrame;
import org.cef.callback.CefBeforeDownloadCallback;
import org.cef.callback.CefDownloadItem;
import org.cef.callback.CefDownloadItemCallback;
import org.cef.callback.CefFileDialogCallback;
import org.cef.callback.CefJSDialogCallback;
import org.cef.handler.CefDialogHandler;
import org.cef.handler.CefDownloadHandler;
import org.cef.handler.CefJSDialogHandler;
import org.cef.handler.CefJSDialogHandlerAdapter;
import org.cef.handler.CefLifeSpanHandlerAdapter;
import org.cef.handler.CefRequestHandlerAdapter;
import org.cef.misc.BoolRef;
import org.cef.network.CefRequest;

import java.util.Set;
import java.util.Vector;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One page in a browser of the library mod Rinku (Chromium). The only class of this mod that touches Rinku: it must
 * not be loaded unless that mod is installed. Everything here is called on the game thread, except the handlers.
 * <p>
 * Coordinates are pixels of the page's picture.
 */
final class RinkuPage {
    private static final int FPS = 30;
    /**
     * Scrolls what is under a point (CSS pixels from view pixels): by {@code d}, or by {@code s} whole pages where
     * the page snaps to them, as Shorts do. Done in script: Chromium off screen takes no finger for it.
     */
    private static final String SCROLL = "(function(x,y,d,s,w){var k=innerWidth/w,e=document.elementFromPoint(x*k,y*k),"
            + "r=document.scrollingElement;while(e&&e!==document.body&&e!==r){if(e.scrollHeight>e.clientHeight+20&&"
            + "/auto|scroll/.test(getComputedStyle(e).overflowY))break;e=e.parentElement}"
            + "var t=e&&e!==document.body?e:r;if(/mandatory/.test(getComputedStyle(t).scrollSnapType)){"
            + "if(s)t.scrollBy({top:s*t.clientHeight,behavior:'instant'})}else t.scrollBy(0,d*k)})";
    /**
     * The phone's volume on every video and sound of the page, also on those that start later: without the
     * listeners the next video would play at full volume until the next pass.
     */
    private static final String VOLUME = "(function(v){window.__uphoneVolume=v;if(!window.__uphoneHooked){"
            + "window.__uphoneHooked=1;var f=function(e){var m=e.target,w=window.__uphoneVolume;"
            + "if(m&&Math.abs(m.volume-w)>0.001)m.volume=w};document.addEventListener('play',f,true);"
            + "document.addEventListener('volumechange',f,true)}"
            + "document.querySelectorAll('video,audio').forEach(function(m){m.volume=v})})";
    /**
     * A full screen video over the whole page, its shape kept. YouTube gives the video a size and a place in pixels,
     * which stay those of the upright page after it was resized to lie on its side.
     */
    private static final String FILL = "if(!document.getElementById('uphone-fill')){var s=document.createElement('style');"
            + "s.id='uphone-fill';s.textContent=':fullscreen video{position:fixed!important;left:0!important;"
            + "top:0!important;width:100vw!important;height:100vh!important;margin:0!important;transform:none!important;"
            + "object-fit:contain!important}';document.documentElement.appendChild(s)}";
    private static final String PAUSE = "document.querySelectorAll('video,audio').forEach(function(m){"
            + "if(!m.paused){m.pause();m.setAttribute('data-uphone-paused','1')}})";
    private static final String RESUME = "document.querySelectorAll('[data-uphone-paused]').forEach(function(m){"
            + "m.removeAttribute('data-uphone-paused');var p=m.play();if(p)p.catch(function(){})})";
    private static final String TEXT_FOCUS = "(function(){var e=document.activeElement;"
            + "while(e&&e.shadowRoot&&e.shadowRoot.activeElement)e=e.shadowRoot.activeElement;"
            + "if(!e)return 0;if(e.isContentEditable)return 1;"
            + "if(e.tagName!=='INPUT'&&e.tagName!=='TEXTAREA')return 0;"
            + "if(e.readOnly||e.disabled||/^(button|submit|reset|checkbox|radio|range|file|color|image|hidden)$/i.test(e.type))return 0;"
            + "return e.type==='password'?2:1})()";

    /** Our browsers: the handlers sit on Rinku's one client, which other mods' browsers share. */
    private static final Set<CefBrowser> OURS = ConcurrentHashMap.newKeySet();
    private static CefClient guarded;

    /** What the page says of itself. */
    record State(boolean textFocus, boolean fullscreen, boolean password) {
    }

    /** The width in CSS pixels the site is told it has. */
    private float cssWidth;
    float volume = 1;
    private final RinkuBrowser browser;
    private String start;
    /** The site's first page; null for the browser, whose first page is the app's own. */
    private final String home;
    private int width, height;
    /** 0 = the browser is being created, 1 = being told it is a phone, 2 = on the site. */
    private int stage;
    private int ticks;
    private boolean shown = true, wentBack;
    private CompletableFuture<String> identity, focus;

    /** Rinku has downloaded Chromium and started it. */
    static boolean ready() {
        return Rinku.isInitialized();
    }

    static boolean failed() {
        return RinkuDownloadListener.INSTANCE.isFailed() || !Rinku.isInitialized() && !Rinku.isInitializationAllowed();
    }

    static boolean downloading() {
        return !RinkuDownloadListener.INSTANCE.isDone();
    }

    /** 0..1 of the current download step. */
    static float progress() {
        return Math.max(0, Math.min(1, RinkuDownloadListener.INSTANCE.getProgress()));
    }

    /** What Rinku says it is doing, or an empty string. */
    static String task() {
        Component task = RinkuDownloadListener.INSTANCE.getTask();
        return task == null ? "" : task.getString();
    }

    RinkuPage(String start, String home, int width, int height, float cssWidth) {
        guard();
        this.cssWidth = cssWidth;
        this.start = web(start) ? start : home;
        this.home = home;
        this.width = width;
        this.height = height;
        browser = Rinku.createBrowser("about:blank", false, width, height);
        OURS.add(browser);
    }

    void tick() {
        ticks++;
        if (stage == 0) {
            // There is no DevTools client until Chromium has really made the browser; calls before that are lost.
            CefDevToolsClient dev = browser.getDevToolsClient();
            if (dev == null) {
                if (ticks > 200) { // go on without the phone disguise
                    go();
                    apply();
                }
                return;
            }
            browser.resize(width, height);
            browser.setFocus(true);
            actAsPhone(dev);
            stage = 1;
            ticks = 0;
            apply();
        } else if (stage == 1) {
            if (identity.isDone() || ticks > 40) go();
        } else if (ticks % 10 == 0) {
            // Zoom belongs to the site, so it is set again after the page moves to another one.
            browser.setZoomLevel(zoom());
            browser.executeJavaScript(VOLUME + "(" + volume + ")", "", 0);
            browser.executeJavaScript(FILL, "", 0);
            // Back from the first page lands on the empty one the browser started with.
            if (home != null && atBlank()) home();
        }
    }

    private void go() {
        stage = 2;
        ticks = 0;
        browser.setZoomLevel(zoom());
        browser.loadURL(start);
    }

    /** A mobile user agent, for this browser only, so that the site shows its phone layout. */
    private void actAsPhone(CefDevToolsClient dev) {
        String major = Integer.toString(Rinku.getApp().getHandle().getVersion().CHROME_VERSION_MAJOR);
        JsonObject brand = new JsonObject();
        brand.addProperty("brand", "Chromium");
        brand.addProperty("version", major);
        JsonArray brands = new JsonArray();
        brands.add(brand);
        JsonObject hints = new JsonObject();
        hints.add("brands", brands);
        hints.addProperty("platform", "Android");
        hints.addProperty("platformVersion", "10");
        hints.addProperty("architecture", "");
        hints.addProperty("model", "");
        hints.addProperty("mobile", true);
        JsonObject agent = new JsonObject();
        agent.addProperty("userAgent", "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
                + major + ".0.0.0 Mobile Safari/537.36");
        agent.add("userAgentMetadata", hints);
        identity = dev.executeDevToolsMethod("Emulation.setUserAgentOverride", agent.toString());
    }

    private double zoom() {
        return Math.log(width / cssWidth) / Math.log(1.2); // Chromium's zoom levels are powers of 1.2
    }

    /** On screen the page plays; off screen it is muted, paused and hardly drawn. */
    void show(boolean on) {
        if (shown == on) return;
        shown = on;
        if (stage > 0) apply();
    }

    private void apply() {
        browser.setAudioMuted(!shown);
        browser.setWindowlessFrameRate(shown ? FPS : 1);
        browser.executeJavaScript(shown ? RESUME : PAUSE, "", 0);
    }

    void resize(int w, int h, float css) {
        if (w == width && h == height && css == cssWidth) return;
        cssWidth = css;
        width = w;
        height = h;
        browser.resize(w, h);
        browser.setZoomLevel(zoom());
    }

    /** The picture of the page, or null while there is none. */
    Identifier texture() {
        return stage == 2 && browser.isTextureReady() ? browser.getTextureIdentifier() : null;
    }

    /** A click where the finger was: the one kind of input every Chromium off screen takes. */
    void tap(int x, int y) {
        browser.setFocus(true);
        browser.sendMouseMove(x, y);
        browser.sendMousePress(x, y, InputConstants.MOUSE_BUTTON_LEFT);
        browser.sendMouseRelease(x, y, InputConstants.MOUSE_BUTTON_LEFT);
    }

    void scroll(int x, int y, float down, int pages) {
        if (stage == 2) browser.executeJavaScript(SCROLL + "(" + x + "," + y + "," + down + "," + pages + "," + width + ")", "", 0);
    }

    void exitFullscreen() {
        focus = null; // an answer already on its way would say "full screen" and turn the phone back
        browser.executeJavaScript("if(document.fullscreenElement)document.exitFullscreen()", "", 0);
    }

    /** The phone only hears of presses, so the key is let go at once. */
    void key(KeyEvent event) {
        browser.sendKeyPress(event);
        browser.sendKeyRelease(event);
    }

    void type(int codepoint) {
        for (char c : Character.toChars(codepoint)) browser.sendKeyTyped(c, 0);
    }

    /** Asks the page whether a text field has its focus and whether it is full screen; {@link #answer} gives the reply. */
    void askFocus(boolean again) {
        if (focus != null && !again) return;
        CefDevToolsClient dev = stage == 2 ? browser.getDevToolsClient() : null;
        JsonObject query = new JsonObject();
        query.addProperty("expression", "[" + TEXT_FOCUS + ",!!document.fullscreenElement]");
        query.addProperty("returnByValue", true);
        focus = dev == null ? null : dev.executeDevToolsMethod("Runtime.evaluate", query.toString());
    }

    /** The reply to {@link #askFocus}, once; null while there is none. */
    State answer() {
        if (focus == null || !focus.isDone()) return null;
        CompletableFuture<String> done = focus;
        focus = null;
        if (done.isCompletedExceptionally()) return null;
        try {
            JsonArray value = JsonParser.parseString(done.join()).getAsJsonObject()
                    .getAsJsonObject("result").getAsJsonArray("value");
            int field = value.get(0).getAsInt();
            return new State(field > 0, value.get(1).getAsBoolean(), field == 2);
        } catch (RuntimeException e) {
            return null; // the page was changing and gave no value
        }
    }

    boolean back() {
        if (stage != 2 || !browser.canGoBack()) return false;
        wentBack = true;
        browser.goBack();
        return true;
    }

    /** True after going back past the first page, onto the empty one. */
    boolean atBlank() {
        return stage == 2 && wentBack && "about:blank".equals(browser.getURL());
    }

    /** Opens a web address; before the browser is ready it becomes the first page instead. */
    void load(String url) {
        if (!web(url)) return;
        wentBack = false;
        if (stage == 2) browser.loadURL(url);
        else start = url;
    }

    void reload() {
        if (stage == 2) browser.reload();
    }

    void home() {
        if (stage != 2) return;
        wentBack = false;
        browser.loadURL(home);
    }

    /** Where the page is now, to come back to; null if nowhere worth it. */
    String url() {
        String url = stage == 2 ? browser.getURL() : null;
        return web(url) ? url : null;
    }

    void close() {
        browser.close();
        OURS.remove(browser);
    }

    private static boolean web(String url) {
        return url != null && (url.regionMatches(true, 0, "https://", 0, 8) || url.regionMatches(true, 0, "http://", 0, 7));
    }

    /** Frames inside a page may also hold content made by the page itself. */
    private static boolean inPage(String url) {
        return url != null && (url.regionMatches(true, 0, "about:", 0, 6) || url.regionMatches(true, 0, "data:", 0, 5)
                || url.regionMatches(true, 0, "blob:", 0, 5));
    }

    /**
     * Web addresses only, no new windows, no downloads, no file or script dialogs. A client takes one handler of each
     * kind and Rinku itself leaves these free (except downloads, where its relay takes one).
     */
    private static void guard() {
        CefClient client = Rinku.getClient().getHandle();
        if (client == guarded) return;
        guarded = client;
        client.addRequestHandler(new CefRequestHandlerAdapter() {
            @Override
            public boolean onBeforeBrowse(CefBrowser b, CefFrame frame, CefRequest request, boolean userGesture, boolean redirect) {
                if (!OURS.contains(b)) return false;
                String url = request.getURL();
                boolean main = frame == null || frame.isMain();
                boolean allowed = web(url) || (main ? "about:blank".equals(url) : inPage(url));
                if (!allowed) UPhone.LOG.debug("Phone browser: blocked a navigation to {}", url);
                return !allowed;
            }

            @Override
            public boolean onOpenURLFromTab(CefBrowser b, CefFrame frame, String url, boolean userGesture) {
                return OURS.contains(b);
            }
        });
        client.addLifeSpanHandler(new CefLifeSpanHandlerAdapter() {
            @Override
            public boolean onBeforePopup(CefBrowser b, CefFrame frame, String url, String frameName) {
                if (!OURS.contains(b)) return false;
                if (web(url)) b.loadURL(url); // a link for a new tab opens in the same one
                return true;
            }
        });
        client.addDialogHandler(new CefDialogHandler() {
            @Override
            public boolean onFileDialog(CefBrowser b, CefDialogHandler.FileDialogMode mode, String title, String path,
                                        Vector<String> filters, Vector<String> extensions, Vector<String> descriptions,
                                        CefFileDialogCallback callback) {
                if (!OURS.contains(b)) return false;
                callback.Cancel();
                return true;
            }
        });
        client.addJSDialogHandler(new CefJSDialogHandlerAdapter() {
            @Override
            public boolean onJSDialog(CefBrowser b, String origin, CefJSDialogHandler.JSDialogType type, String message,
                                      String prompt, CefJSDialogCallback callback, BoolRef suppress) {
                if (OURS.contains(b)) suppress.set(true);
                return false;
            }

            @Override
            public boolean onBeforeUnloadDialog(CefBrowser b, String message, boolean reload, CefJSDialogCallback callback) {
                if (!OURS.contains(b)) return false;
                callback.Continue(true, "");
                return true;
            }
        });
        Rinku.getClient().addDownloadHandler(new CefDownloadHandler() {
            @Override
            public boolean canDownload(CefBrowser b, String url, String method) {
                return !OURS.contains(b);
            }

            @Override
            public boolean onBeforeDownloadWithDecision(CefBrowser b, CefDownloadItem item, String name,
                                                        CefBeforeDownloadCallback callback) {
                if (OURS.contains(b)) return false;
                callback.Continue(name == null ? "" : name, true); // what Rinku does with no handler: ask where to save
                return true;
            }

            @Override
            public void onDownloadUpdated(CefBrowser b, CefDownloadItem item, CefDownloadItemCallback callback) {
            }
        });
    }
}

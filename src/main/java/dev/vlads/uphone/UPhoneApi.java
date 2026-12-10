package dev.vlads.uphone;

import dev.vlads.uphone.apps.App;
import dev.vlads.uphone.apps.Apps;
import dev.vlads.uphone.ui.Phone;

/**
 * Lets other mods put their own apps on the phone.
 *
 * <p>In your {@code fabric.mod.json}:
 * <pre>{@code "entrypoints": { "uphone": ["com.example.MyPhoneApps"] }}</pre>
 * and a class that implements {@link Entrypoint}:
 * <pre>{@code
 * public class MyPhoneApps implements UPhoneApi.Entrypoint {
 *     public void registerApps(UPhoneApi api) {
 *         api.addApp(new MyApp()); // MyApp extends dev.vlads.uphone.apps.App
 *     }
 * }}</pre>
 * The app draws in display units: 200 wide, 434 tall, the top 28 under the status bar. Its icon is
 * {@code assets/<namespace>/textures/gui/icons/<id>.png}, 96×96, unless it overrides {@link App#icon()}.
 */
public final class UPhoneApi {
    public static final UPhoneApi INSTANCE = new UPhoneApi();
    /** Version of this API. Raised when something is added. */
    public static final int VERSION = 1;

    private UPhoneApi() {
    }

    public interface Entrypoint {
        void registerApps(UPhoneApi api);
    }

    public void addApp(App app) {
        Apps.add(app);
    }

    /** The phone in the player's hand. */
    public Phone phone() {
        return Phone.INSTANCE;
    }
}

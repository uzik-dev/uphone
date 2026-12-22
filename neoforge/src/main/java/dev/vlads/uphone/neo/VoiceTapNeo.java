package dev.vlads.uphone.neo;

import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import dev.vlads.uphone.net.VoiceTap;

/** Simple Voice Chat finds its NeoForge plugins by this annotation; the work is the shared plugin's. */
@ForgeVoicechatPlugin
public final class VoiceTapNeo implements VoicechatPlugin {
    private final VoiceTap tap = new VoiceTap();

    @Override
    public String getPluginId() {
        return tap.getPluginId();
    }

    @Override
    public void registerEvents(EventRegistration events) {
        tap.registerEvents(events);
    }
}

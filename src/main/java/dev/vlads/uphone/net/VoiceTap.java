package dev.vlads.uphone.net;

import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.ClientReceiveSoundEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import dev.vlads.uphone.video.Soundtrack;

/**
 * What Simple Voice Chat plays, passed to a video being filmed. Named only by the "voicechat" entry point, so nothing
 * here is loaded without that mod. The player's own voice comes from the camera's microphone, not from here.
 */
public final class VoiceTap implements VoicechatPlugin {
    @Override
    public String getPluginId() {
        return "uphone";
    }

    @Override
    public void registerEvents(EventRegistration events) {
        events.registerEvent(ClientReceiveSoundEvent.EntitySound.class,
                e -> Soundtrack.otherVoice(e.getEntityId(), e.getRawAudio(), e.getDistance()));
        events.registerEvent(ClientReceiveSoundEvent.LocationalSound.class,
                e -> Soundtrack.otherVoice(e.getId(), e.getRawAudio(), 0));
        events.registerEvent(ClientReceiveSoundEvent.StaticSound.class,
                e -> Soundtrack.otherVoice(e.getId(), e.getRawAudio(), 0));
    }
}

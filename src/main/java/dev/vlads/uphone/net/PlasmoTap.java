package dev.vlads.uphone.net;

import dev.vlads.uphone.video.Soundtrack;
import su.plo.voice.api.addon.AddonInitializer;
import su.plo.voice.api.addon.AddonLoaderScope;
import su.plo.voice.api.addon.InjectPlasmoVoice;
import su.plo.voice.api.addon.annotation.Addon;
import su.plo.voice.api.client.PlasmoVoiceClient;
import su.plo.voice.api.client.event.audio.source.AudioSourceWriteEvent;
import su.plo.voice.api.event.EventSubscribe;
import su.plo.voice.proto.data.audio.source.PlayerSourceInfo;
import su.plo.voice.proto.data.audio.source.SourceInfo;

import java.util.UUID;

/**
 * What Plasmo Voice plays, passed to a video being filmed, as {@link VoiceTap} does for Simple Voice Chat. Only
 * touched when the "plasmovoice" mod is there ({@link #init}); nothing here loads without it.
 */
@Addon(id = "uphone", name = "UPhone", scope = AddonLoaderScope.CLIENT, version = "2.1.0", authors = {"uzik"})
public final class PlasmoTap implements AddonInitializer {
    /** How far a voice carries by default: a voice fades towards this from the camera. */
    private static final float RANGE = 48;

    @InjectPlasmoVoice
    private PlasmoVoiceClient voice;

    public static void init() {
        PlasmoVoiceClient.getAddonsLoader().load(new PlasmoTap());
    }

    @Override
    public void onAddonInitialize() {
        voice.getEventBus().register(this, this);
    }

    @EventSubscribe
    public void onWrite(AudioSourceWriteEvent event) {
        SourceInfo info = event.getSource().getSourceInfo();
        UUID who = info instanceof PlayerSourceInfo p ? p.getPlayerInfo().getPlayerId() : info.getId();
        Soundtrack.otherVoice(who, event.getSamples(), RANGE);
    }
}

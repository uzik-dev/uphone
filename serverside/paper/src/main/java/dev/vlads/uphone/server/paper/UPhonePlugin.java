package dev.vlads.uphone.server.paper;

import dev.vlads.uphone.server.core.Frames;
import dev.vlads.uphone.server.core.Platform;
import dev.vlads.uphone.server.core.UPhoneServer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;

import java.util.List;
import java.util.UUID;

/**
 * The plugin: the phone's channel is a plugin message channel. Messages come in on the main thread and are only handed
 * on; the core handles them on its own thread and what it sends goes out from the main thread again.
 */
public final class UPhonePlugin extends JavaPlugin implements Listener, PluginMessageListener, Platform {
    private UPhoneServer phones;

    @Override
    public void onEnable() {
        phones = UPhoneServer.open(getDataFolder().toPath(), this, !getServer().getOnlineMode());
        if (phones == null) return; // why is in the log; with no channel the phones keep to the relay
        getServer().getMessenger().registerOutgoingPluginChannel(this, Frames.CHANNEL);
        getServer().getMessenger().registerIncomingPluginChannel(this, Frames.CHANNEL, this);
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("UPhone server is ready: phones talk through this server");
    }

    @Override
    public void onDisable() {
        getServer().getMessenger().unregisterIncomingPluginChannel(this);
        getServer().getMessenger().unregisterOutgoingPluginChannel(this);
        if (phones != null) phones.close();
        phones = null;
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] message) {
        // The player is the one the server let in; nothing in the message says who sent it.
        if (phones != null && Frames.CHANNEL.equals(channel)) phones.receive(player.getUniqueId(), player.getName(), message);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (phones != null) phones.quit(event.getPlayer().getUniqueId());
    }

    @Override
    public void send(UUID player, List<byte[]> packets) {
        if (!isEnabled()) return;
        try {
            getServer().getScheduler().runTask(this, () -> {
                Player to = getServer().getPlayer(player);
                if (to != null) for (byte[] packet : packets) to.sendPluginMessage(this, Frames.CHANNEL, packet);
            });
        } catch (IllegalStateException | org.bukkit.plugin.IllegalPluginAccessException e) {
            // the server is stopping
        }
    }

    @Override
    public void info(String message) {
        getLogger().info(message);
    }

    @Override
    public void warn(String message) {
        getLogger().warning(message);
    }
}

package gtnhqol.neikit.neoforge;

import gtnhqol.neikit.preparation.Preparation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** The Preparation Area's data in the player's persisted tag, which NeoForge saves and keeps through death. */
final class NeoForgePlayerData implements Preparation.PlayerData {
    private static final String KEY = "neikit_preparation";

    private static CompoundTag persisted(ServerPlayer player) {
        //#if >=26.1.2
        return player.getPersistentData().getCompoundOrEmpty(Player.PERSISTED_NBT_TAG);
        //#else
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        //#endif
    }

    @Override
    public CompoundTag read(ServerPlayer player) {
        //#if >=26.1.2
        return persisted(player).getCompoundOrEmpty(KEY).copy();
        //#else
        return persisted(player).getCompound(KEY).copy();
        //#endif
    }

    @Override
    public void write(ServerPlayer player, CompoundTag data) {
        CompoundTag persisted = persisted(player);
        persisted.put(KEY, data);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
    }
}

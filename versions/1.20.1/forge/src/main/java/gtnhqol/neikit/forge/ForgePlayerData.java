package gtnhqol.neikit.forge;

import gtnhqol.neikit.preparation.Preparation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** The Preparation Area's data in the player's persisted tag, which Forge saves and keeps through death. */
final class ForgePlayerData implements Preparation.PlayerData {
    private static final String KEY = "neikit_preparation";

    private static CompoundTag persisted(ServerPlayer player) {
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
    }

    @Override
    public CompoundTag read(ServerPlayer player) {
        return persisted(player).getCompound(KEY).copy();
    }

    @Override
    public void write(ServerPlayer player, CompoundTag data) {
        CompoundTag persisted = persisted(player);
        persisted.put(KEY, data);
        player.getPersistentData().put(Player.PERSISTED_NBT_TAG, persisted);
    }
}

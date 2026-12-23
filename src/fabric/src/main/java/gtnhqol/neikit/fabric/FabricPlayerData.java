package gtnhqol.neikit.fabric;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.preparation.Preparation;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/** The Preparation Area's data as an attachment: saved with the player and kept through death. */
final class FabricPlayerData {

    private FabricPlayerData() {
    }

    static void register() {
        AttachmentType<CompoundTag> type = AttachmentRegistry.<CompoundTag>builder()
                .persistent(CompoundTag.CODEC)
                .copyOnDeath()
                .buildAndRegister(NeiKit.id("preparation"));
        Preparation.playerData = new Preparation.PlayerData() {
            @Override
            public CompoundTag read(ServerPlayer player) {
                CompoundTag data = ((AttachmentTarget) player).getAttached(type);
                return data == null ? new CompoundTag() : data.copy();
            }

            @Override
            public void write(ServerPlayer player, CompoundTag data) {
                ((AttachmentTarget) player).setAttached(type, data);
            }
        };
    }
}

package gtnhqol.neikit.preparation;

import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetDataPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerSynchronizer;
import net.minecraft.world.item.ItemStack;
//#if >=26.1.2
import net.minecraft.network.protocol.game.ClientboundSetCursorItemPacket;
import net.minecraft.util.HashOps;
import net.minecraft.world.inventory.RemoteSlot;
import java.util.List;
//#else
import net.minecraft.core.NonNullList;
//#endif

/**
 * Sends the menu to the client, as the server does for menus it opens itself. Vanilla's own synchroniser is private to
 * the player, and menus without a registered type cannot go through its open-screen call.
 */
record Sync(ServerPlayer player) implements ContainerSynchronizer {

    @Override
    //#if >=26.1.2
    public void sendInitialData(AbstractContainerMenu menu, List<ItemStack> items, ItemStack carried, int[] data) {
    //#else
    public void sendInitialData(AbstractContainerMenu menu, NonNullList<ItemStack> items, ItemStack carried, int[] data) {
    //#endif
        player.connection.send(new ClientboundContainerSetContentPacket(menu.containerId, menu.incrementStateId(),
                items, carried));
        for (int i = 0; i < data.length; i++) sendDataChange(menu, i, data[i]);
    }

    @Override
    public void sendSlotChange(AbstractContainerMenu menu, int slot, ItemStack stack) {
        player.connection.send(new ClientboundContainerSetSlotPacket(menu.containerId, menu.incrementStateId(), slot,
                stack));
    }

    @Override
    public void sendCarriedChange(AbstractContainerMenu menu, ItemStack stack) {
        //#if >=26.1.2
        player.connection.send(new ClientboundSetCursorItemPacket(stack));
        //#else
        player.connection.send(new ClientboundContainerSetSlotPacket(-1, menu.incrementStateId(), -1, stack));
        //#endif
    }

    @Override
    public void sendDataChange(AbstractContainerMenu menu, int id, int value) {
        player.connection.send(new ClientboundContainerSetDataPacket(menu.containerId, id, value));
    }

    //#if >=26.1.2
    @Override
    public RemoteSlot createSlot() {
        var ops = player.registryAccess().createSerializationContext(HashOps.CRC32C_INSTANCE);
        return new RemoteSlot.Synchronized(component -> component.encodeValue(ops).getOrThrow().asInt());
    }
    //#endif
}

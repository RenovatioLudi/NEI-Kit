package gtnhqol.neikit.ae2;

import appeng.api.networking.energy.IEnergySource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.api.storage.StorageHelper;
import appeng.menu.me.common.GridInventoryEntry;
import appeng.menu.me.common.IClientRepo;
import appeng.menu.me.common.MEStorageMenu;
import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.preparation.Preparation;
import gtnhqol.neikit.preparation.Terminals;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/** AE2's ME terminals. Loaded only when AE2 is installed. */
public final class Ae2Terminals implements Terminals {

    // The terminal keeps what its own clicks work with to itself.
    private final Method bySerial;
    private final Method canInteract;
    private final Field storage;
    private final Field energy;

    private Ae2Terminals() throws ReflectiveOperationException {
        bySerial = MEStorageMenu.class.getDeclaredMethod("getStackBySerial", long.class);
        bySerial.setAccessible(true);
        canInteract = MEStorageMenu.class.getDeclaredMethod("canInteractWithGrid");
        canInteract.setAccessible(true);
        storage = MEStorageMenu.class.getDeclaredField("storage");
        storage.setAccessible(true);
        // Named powerSource on 1.20.1 and energySource later.
        energy = Arrays.stream(MEStorageMenu.class.getDeclaredFields())
                .filter(field -> field.getType() == IEnergySource.class).findFirst()
                .orElseThrow(() -> new NoSuchFieldException("energy source"));
        energy.setAccessible(true);
    }

    /** Called once by the loader entry. */
    public static void register() {
        try {
            Preparation.terminals = new Ae2Terminals();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            NeiKit.LOGGER.warn("This AE2 version can't be read; ME terminals are left alone", e);
        }
    }

    @Override
    public boolean is(AbstractContainerMenu menu) {
        return menu instanceof MEStorageMenu;
    }

    @Override
    public List<Entry> entries(AbstractContainerMenu menu) {
        if (!(menu instanceof MEStorageMenu terminal)) return List.of();
        IClientRepo repo = terminal.getClientRepo();
        //#if 1.20.1
        boolean online = terminal.isPowered();
        //#else
        boolean online = terminal.getLinkStatus().connected();
        //#endif
        if (repo == null || !online) return List.of();
        List<Entry> entries = new ArrayList<>();
        for (GridInventoryEntry entry : repo.getAllEntries()) {
            if (entry.getStoredAmount() > 0 && entry.getWhat() instanceof AEItemKey key) {
                entries.add(new Entry(entry.getSerial(), key.toStack(1), entry.getStoredAmount()));
            }
        }
        return entries;
    }

    @Override
    public ItemStack item(AbstractContainerMenu menu, long serial) {
        if (!(menu instanceof MEStorageMenu)) return ItemStack.EMPTY;
        try {
            return (AEKey) bySerial.invoke(menu, serial) instanceof AEItemKey key ? key.toStack(1) : ItemStack.EMPTY;
        } catch (ReflectiveOperationException e) {
            return ItemStack.EMPTY;
        }
    }

    @Override
    public long extract(AbstractContainerMenu menu, ItemStack item, long amount) {
        if (!(menu instanceof MEStorageMenu terminal) || item.isEmpty() || amount <= 0) return 0;
        try {
            if (!(Boolean) canInteract.invoke(terminal)) return 0;
            return StorageHelper.poweredExtraction((IEnergySource) energy.get(terminal),
                    (MEStorage) storage.get(terminal), AEItemKey.of(item), amount, terminal.getActionSource());
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }
}

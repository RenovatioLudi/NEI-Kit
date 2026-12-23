package gtnhqol.neikit.jei;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.client.Client;
import gtnhqol.neikit.client.Tabs;
import gtnhqol.neikit.preparation.client.PrepClient;
import gtnhqol.neikit.preparation.client.PrepScreen;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.builder.IClickableIngredientFactory;
import mezz.jei.api.gui.handlers.IGlobalGuiHandler;
import mezz.jei.api.gui.handlers.IGuiContainerHandler;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import mezz.jei.api.runtime.IClickableIngredient;
import mezz.jei.api.runtime.IJeiRuntime;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;
//#if >=26.1.2
import net.minecraft.resources.Identifier;
//#else
import net.minecraft.resources.ResourceLocation;
//#endif

/** Lists the recipe categories for tab hiding. Found through JEI's plugin mechanism, which NEI Rewrite runs. */
@JeiPlugin
public final class NeiKitJeiPlugin implements IModPlugin {

    @Override
    //#if >=26.1.2
    public Identifier getPluginUid() {
    //#else
    public ResourceLocation getPluginUid() {
    //#endif
        return NeiKit.id("tabs");
    }

    // The Preparation Area: room for its button, and NEI's recipe keys over stored items.
    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGlobalGuiHandler(new IGlobalGuiHandler() {
            @Override
            public Collection<Rect2i> getGuiExtraAreas() {
                return PrepClient.buttonAreas();
            }
        });
        registration.addGuiContainerHandler(PrepScreen.class, new IGuiContainerHandler<PrepScreen>() {
            @Override
            public Optional<? extends IClickableIngredient<?>> getClickableIngredientUnderMouse(
                    IClickableIngredientFactory factory, PrepScreen screen, double mouseX, double mouseY) {
                return screen.ingredientAt(mouseX, mouseY).flatMap(stack ->
                        factory.createBuilder(stack).buildWithArea(screen.ingredientArea(mouseX, mouseY)));
            }
        });
    }

    @Override
    public void onRuntimeAvailable(IJeiRuntime runtime) {
        IRecipeManager manager = runtime.getRecipeManager();
        List<Tabs.Category> categories = manager.createRecipeCategoryLookup().includeHidden().get()
                .map(category -> category(manager, category)).toList();
        Client.categories(categories);
    }

    @Override
    public void onRuntimeUnavailable() {
        Client.categories(List.of());
    }

    private static <T> Tabs.Category category(IRecipeManager manager, IRecipeCategory<T> category) {
        var type = category.getRecipeType();
        // JEI's newer name for this lookup is missing from the older versions built here.
        List<ItemStack> machines = manager.createRecipeCatalystLookup(type).get(VanillaTypes.ITEM_STACK).toList();
        return new Tabs.Category(type.getUid().toString(), category.getTitle().getString(), machines, hide -> {
            if (hide) manager.hideRecipeCategory(type);
            else manager.unhideRecipeCategory(type);
        });
    }
}

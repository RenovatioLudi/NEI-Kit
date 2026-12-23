package gtnhqol.neikit.jei;

import gtnhqol.neikit.NeiKit;
import gtnhqol.neikit.client.Client;
import gtnhqol.neikit.client.Tabs;
import java.util.List;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.recipe.category.IRecipeCategory;
import mezz.jei.api.recipe.IRecipeManager;
import mezz.jei.api.runtime.IJeiRuntime;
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
        return new Tabs.Category(type.getUid().toString(), category.getTitle().getString(), hide -> {
            if (hide) manager.hideRecipeCategory(type);
            else manager.unhideRecipeCategory(type);
        });
    }
}

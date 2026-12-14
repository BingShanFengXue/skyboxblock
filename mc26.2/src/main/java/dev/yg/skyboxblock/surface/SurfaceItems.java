package dev.yg.skyboxblock.surface;

import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** A template card names a template in the current server document; it is not a document copy. */
public final class SurfaceItems {
    private static final String TEMPLATE_NAME = "skyboxblock_surface_template";
    public static Item EDITOR, TEMPLATE;
    private SurfaceItems() {}

    public static void register() {
        if (EDITOR != null) return;
        EDITOR = register("surface_editor");
        TEMPLATE = register("surface_template");
    }

    private static Item register(String path) {
        var id = Identifier.fromNamespaceAndPath("skyboxblock", path);
        return Registry.register(BuiltInRegistries.ITEM, id, new Item(new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id)).stacksTo(1)));
    }

    public static String templateName(ItemStack stack) {
        if (TEMPLATE == null || !stack.is(TEMPLATE)) return null;
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return null;
        String name = data.copyTag().getStringOr(TEMPLATE_NAME, "");
        return name.isBlank() || name.length() > 64 || name.codePoints().anyMatch(Character::isISOControl) ? null : name;
    }

    public static ItemStack templateStack(String name) {
        if (name == null || name.isBlank() || name.length() > 64 || name.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid surface template name");
        var stack = new ItemStack(TEMPLATE);
        var tag = new CompoundTag();
        tag.putString(TEMPLATE_NAME, name);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.CUSTOM_NAME, Component.translatable("item.skyboxblock.surface_template")
                .append(Component.literal(": " + name)));
        return stack;
    }
}

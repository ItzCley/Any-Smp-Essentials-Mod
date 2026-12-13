package dev.anysmp.server.orbital;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.NbtComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.text.Text;

public final class Rods {
    private static final String KEY = "homebase_rod";
    private Rods() {}

    public static ItemStack create(RodType t) {
        ItemStack s = new ItemStack(Items.FISHING_ROD);
        NbtCompound n = new NbtCompound();
        n.putString(KEY, t.id);
        s.set(DataComponentTypes.CUSTOM_DATA, NbtComponent.of(n));
        s.set(DataComponentTypes.CUSTOM_NAME, Text.literal(t.display).styled(st -> st.withColor(t.color).withItalic(false)));
        s.set(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        return s;
    }

    public static RodType typeOf(ItemStack s) {
        if (s == null || s.isEmpty()) return null;
        NbtComponent c = s.get(DataComponentTypes.CUSTOM_DATA);
        if (c == null) return null;
        String id = c.copyNbt().getString(KEY, "");
        for (RodType t : RodType.values()) if (t.id.equals(id)) return t;
        return null;
    }
}

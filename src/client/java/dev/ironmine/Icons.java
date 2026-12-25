package dev.ironmine;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import com.mojang.serialization.JsonOps;

import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;

/** Item pictures for SkyBlock item IDs. */
final class Icons {
	private final Data data;
	private final Map<String, ItemStack> cache = new HashMap<>();
	private boolean cachedForHypixel;

	Icons(Data data) {
		this.data = data;
	}

	ItemStack get(String id) {
		// Hypixel's own item models come from its resource pack, so only ask for them there.
		var server = Minecraft.getInstance().getCurrentServer();
		boolean hypixel = server != null && server.ip.toLowerCase().contains("hypixel");
		if (hypixel != cachedForHypixel) {
			cache.clear();
			cachedForHypixel = hypixel;
		}
		return cache.computeIfAbsent(id, key -> create(data.icons().get(key), hypixel));
	}

	private static ItemStack create(Data.Icon icon, boolean hypixel) {
		if (icon == null) return new ItemStack(Items.PAPER);
		try {
			String name = icon.item().equals("minecraft:skull") ? "minecraft:player_head" : icon.item();
			var item = BuiltInRegistries.ITEM.getValue(Identifier.parse(name));
			ItemStack stack = new ItemStack(item == Items.AIR ? Items.PAPER : item);
			if (hypixel && icon.model() != null) stack.set(DataComponents.ITEM_MODEL, Identifier.parse(icon.model()));
			if (icon.texture() != null) {
				PropertyMap textures = ExtraCodecs.PROPERTY_MAP.parse(JsonOps.INSTANCE, JsonParser.parseString(
						"[{\"name\":\"textures\",\"value\":\"" + icon.texture() + "\"}]")).getOrThrow();
				stack.set(DataComponents.PROFILE,
						ResolvableProfile.createResolved(new GameProfile(UUID.randomUUID(), "ironmine", textures)));
			}
			return stack;
		} catch (RuntimeException e) {
			return new ItemStack(Items.PAPER);
		}
	}
}

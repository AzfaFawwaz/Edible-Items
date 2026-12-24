package id.edibleitems;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Consumable;
import io.papermc.paper.datacomponent.item.FoodProperties;
import io.papermc.paper.datacomponent.item.consumable.ConsumeEffect;
import io.papermc.paper.datacomponent.item.consumable.ItemUseAnimation;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.*;

public final class EdibleItems extends JavaPlugin implements Listener {
    private NamespacedKey dataKey;
    private final Set<UUID> eating = new HashSet<>();

    @Override
    public void onEnable() {
        dataKey = new NamespacedKey(this, "food");
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(new BlockTracker(this), this);
    }

    private static Registry<PotionEffectType> effects() {
        return RegistryAccess.registryAccess().getRegistry(RegistryKey.MOB_EFFECT);
    }

    private static PotionEffectType findEffect(String name) {
        NamespacedKey key = NamespacedKey.fromString(name.toLowerCase(Locale.ROOT));
        return key == null ? null : effects().get(key);
    }

    private static Integer number(String s) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return null; }
    }

    String data(ItemStack item) {
        if (item == null || item.isEmpty()) return null;
        return item.getPersistentDataContainer().get(dataKey, PersistentDataType.STRING);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Command ini hanya untuk player.");
            return true;
        }
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item.isEmpty()) return fail(player, "Pegang item terlebih dahulu.");
        if (args.length < 2) return false;

        Integer nutrition = number(args[0]);
        if (nutrition == null || nutrition < 0 || nutrition > 20) return fail(player, "Nutrition harus 0-20.");

        int i = 1, level = 1, seconds = 30;
        String effectName = "-";
        String[] part = args[1].split(":(?=\\d+$)");
        if (args[1].equals("-")) {
            i = 2;
        } else if (findEffect(part[0]) != null) {
            effectName = part[0].toLowerCase(Locale.ROOT);
            if (part.length > 1) {
                Integer l = number(part[1]);
                if (l == null || l < 1 || l > 255) return fail(player, "Level effect harus 1-255.");
                level = l;
            }
            i = 2;
            if (i < args.length && number(args[i]) != null) {
                seconds = number(args[i++]);
                if (seconds < 1 || seconds > 1_000_000) return fail(player, "Durasi harus 1-1000000 detik.");
            }
        }
        if (i >= args.length) return fail(player, "Nama item wajib diisi.");
        String name = String.join(" ", Arrays.copyOfRange(args, i, args.length));

        apply(item, nutrition + "|" + effectName + "|" + level + "|" + seconds + "|" + name);
        player.getInventory().setItemInMainHand(item);
        player.sendMessage(Component.text("Item berhasil diubah menjadi makanan.", NamedTextColor.GREEN));
        return true;
    }

    private boolean fail(Player player, String message) {
        player.sendMessage(Component.text(message, NamedTextColor.RED));
        return true;
    }

    void apply(ItemStack item, String data) {
        String[] d = data.split("\\|", 5);
        int nutrition = Integer.parseInt(d[0]);
        PotionEffectType type = d[1].equals("-") ? null : findEffect(d[1]);
        int level = Integer.parseInt(d[2]), seconds = Integer.parseInt(d[3]);
        boolean converted = data(item) != null;

        item.setData(DataComponentTypes.FOOD, FoodProperties.food()
                .nutrition(nutrition).saturation(nutrition * 0.6f).canAlwaysEat(true).build());
        Consumable.Builder eat = Consumable.consumable()
                .consumeSeconds(1.6f).animation(ItemUseAnimation.EAT);
        if (type != null) {
            eat.addEffect(ConsumeEffect.applyStatusEffects(
                    List.of(new PotionEffect(type, seconds * 20, level - 1)), 1f));
        }
        item.setData(DataComponentTypes.CONSUMABLE, eat.build());

        // Item dengan durability tidak boleh bisa di-stack, jadi durability dilepas
        item.unsetData(DataComponentTypes.MAX_DAMAGE);
        item.unsetData(DataComponentTypes.DAMAGE);
        item.unsetData(DataComponentTypes.EQUIPPABLE); // agar armor dimakan, bukan dipakai
        item.setData(DataComponentTypes.MAX_STACK_SIZE, 64);

        item.editMeta(meta -> {
            Component title = d[4].contains("<")
                    ? MiniMessage.miniMessage().deserialize(d[4])
                    : LegacyComponentSerializer.legacyAmpersand().deserialize(d[4]);
            meta.customName(title.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
            List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
            if (converted && lore.size() >= 2) lore.subList(lore.size() - 2, lore.size()).clear();
            lore.add(line("Nutrition: +" + nutrition, NamedTextColor.GOLD));
            lore.add(line(type == null ? "Effect: -"
                    : "Effect: " + d[1].replace("minecraft:", "") + " " + level + " (" + seconds + "s)",
                    NamedTextColor.AQUA));
            meta.lore(lore);
            meta.getPersistentDataContainer().set(dataKey, PersistentDataType.STRING, data);
        });
    }

    private static Component line(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) return List.of("2", "4", "6", "8");
        if (args.length == 2) {
            return effects().stream().map(t -> t.getKey().getKey())
                    .filter(n -> n.startsWith(args[1].toLowerCase(Locale.ROOT))).sorted().toList();
        }
        return List.of();
    }

    // ---- Bedrock (Geyser): client tidak bisa mengunyah item yang aslinya bukan makanan ----

    private static boolean isBedrock(UUID id) {
        return ask("org.geysermc.geyser.api.GeyserApi", "api", "isBedrockPlayer", id)
                || ask("org.geysermc.floodgate.api.FloodgateApi", "getInstance", "isFloodgatePlayer", id);
    }

    private static boolean ask(String className, String getter, String method, UUID id) {
        String plugin = className.contains("floodgate") ? "floodgate" : "Geyser-Spigot";
        var target = org.bukkit.Bukkit.getPluginManager().getPlugin(plugin);
        if (target == null) return false;
        try {
            Class<?> type = Class.forName(className, true, target.getClass().getClassLoader());
            Object api = type.getMethod(getter).invoke(null);
            return (boolean) type.getMethod(method, UUID.class).invoke(api, id);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    @EventHandler
    public void onUse(PlayerInteractEvent event) {
        ItemStack item = event.getItem();
        String data = data(item);
        EquipmentSlot hand = event.getHand();
        if (data == null || hand == null || event.useItemInHand() == Event.Result.DENY) return;
        Action action = event.getAction();
        boolean air = action == Action.RIGHT_CLICK_AIR;
        boolean onBlock = action == Action.RIGHT_CLICK_BLOCK && !item.getType().isBlock();
        if (!air && !onBlock) return;

        Player player = event.getPlayer();
        if (item.getType().isEdible() || !isBedrock(player.getUniqueId())) return;

        event.setUseItemInHand(Event.Result.DENY);
        if (!eating.add(player.getUniqueId())) return;
        ItemStack snapshot = item.clone();
        int slot = player.getInventory().getHeldItemSlot();
        player.playSound(player.getLocation(), Sound.ENTITY_GENERIC_EAT, 1f, 1f);

        getServer().getScheduler().runTaskLater(this, () -> {
            eating.remove(player.getUniqueId());
            ItemStack now = player.getInventory().getItem(hand);
            if (!player.isOnline() || player.isDead() || now == null || !now.isSimilar(snapshot)
                    || player.getInventory().getHeldItemSlot() != slot) return;
            feed(player, data);
            if (player.getGameMode() != GameMode.CREATIVE) {
                now.setAmount(now.getAmount() - 1);
                player.getInventory().setItem(hand, now);
            }
        }, 32L);
    }

    private void feed(Player player, String data) {
        String[] d = data.split("\\|", 5);
        int nutrition = Integer.parseInt(d[0]);
        player.setFoodLevel(Math.min(20, player.getFoodLevel() + nutrition));
        player.setSaturation(Math.min(player.getFoodLevel(), player.getSaturation() + nutrition * 0.6f));
        PotionEffectType type = d[1].equals("-") ? null : findEffect(d[1]);
        if (type != null) {
            player.addPotionEffect(new PotionEffect(type,
                    Integer.parseInt(d[3]) * 20, Integer.parseInt(d[2]) - 1));
        }
        player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_BURP, 1f, 1f);
    }
}

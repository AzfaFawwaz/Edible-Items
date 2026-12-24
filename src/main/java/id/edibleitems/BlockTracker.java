package id.edibleitems;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import io.papermc.paper.event.block.BlockBreakBlockEvent;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.PistonMoveReaction;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

/** Mengingat blok yang berasal dari item edible, lalu mengembalikannya saat menjadi drop. */
final class BlockTracker implements Listener {
    private final EdibleItems plugin;
    private final NamespacedKey fallingKey;
    private final Map<Block, byte[]> breaking = new HashMap<>();

    BlockTracker(EdibleItems plugin) {
        this.plugin = plugin;
        this.fallingKey = new NamespacedKey(plugin, "falling");
    }

    private NamespacedKey key(Block b) {
        return new NamespacedKey(plugin, "b_" + b.getX() + "_" + b.getY() + "_" + b.getZ());
    }

    private byte[] get(Block b) {
        return b.getChunk().getPersistentDataContainer().get(key(b), PersistentDataType.BYTE_ARRAY);
    }

    private void set(Block b, byte[] item) {
        b.getChunk().getPersistentDataContainer().set(key(b), PersistentDataType.BYTE_ARRAY, item);
    }

    private void remove(Block b) {
        b.getChunk().getPersistentDataContainer().remove(key(b));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        List<Block> blocks = new ArrayList<>();
        blocks.add(event.getBlockPlaced());
        if (event instanceof BlockMultiPlaceEvent multi) {
            for (BlockState state : multi.getReplacedBlockStates()) blocks.add(state.getBlock());
        }
        ItemStack item = event.getItemInHand();
        if (plugin.data(item) == null) {
            blocks.forEach(this::remove);
            return;
        }
        byte[] bytes = item.asOne().serializeAsBytes();
        blocks.forEach(b -> set(b, bytes));
    }

    private void mark(Block block) {
        byte[] item = get(block);
        if (item == null) return;
        Material before = block.getType();
        breaking.put(block, item);
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            breaking.remove(block);
            if (block.getType() != before) remove(block);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) { mark(e.getBlock()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDestroy(BlockDestroyEvent e) { mark(e.getBlock()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBreakByBlock(BlockBreakBlockEvent e) { mark(e.getBlock()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) { mark(e.getBlock()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) { e.blockList().forEach(this::mark); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) { e.blockList().forEach(this::mark); }

    private ItemStack restore(ItemStack drop, byte[] bytes) {
        ItemStack saved = ItemStack.deserializeBytes(bytes);
        if (drop.getType() != saved.getType()) return null;
        if (Tag.SHULKER_BOXES.isTagged(drop.getType())) {
            // pertahankan isi shulker box
            ItemStack result = drop.clone();
            plugin.apply(result, plugin.data(saved));
            return result;
        }
        saved.setAmount(drop.getAmount());
        return saved;
    }

    @EventHandler(ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        Item entity = event.getEntity();
        if (entity.getThrower() != null) return;
        Block block = entity.getLocation().getBlock();
        byte[] bytes = breaking.get(block);
        if (bytes == null) return;
        ItemStack result = restore(entity.getItemStack(), bytes);
        if (result == null) return;
        entity.setItemStack(result);
        breaking.remove(block);
        remove(block);
    }

    // Pasir, kerikil, anvil, dan blok jatuh lainnya
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFall(EntityChangeBlockEvent event) {
        if (!(event.getEntity() instanceof FallingBlock falling)) return;
        Block block = event.getBlock();
        var pdc = falling.getPersistentDataContainer();
        if (event.getTo().isAir()) {
            byte[] bytes = get(block);
            if (bytes == null) return;
            pdc.set(fallingKey, PersistentDataType.BYTE_ARRAY, bytes);
            remove(block);
        } else {
            byte[] bytes = pdc.get(fallingKey, PersistentDataType.BYTE_ARRAY);
            if (bytes != null) set(block, bytes);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFallDrop(EntityDropItemEvent event) {
        byte[] bytes = event.getEntity().getPersistentDataContainer()
                .get(fallingKey, PersistentDataType.BYTE_ARRAY);
        if (bytes == null) return;
        ItemStack result = restore(event.getItemDrop().getItemStack(), bytes);
        if (result != null) event.getItemDrop().setItemStack(result);
    }

    // Piston tidak boleh menggeser blok edible agar datanya tidak hilang
    @EventHandler(ignoreCancelled = true)
    public void onExtend(BlockPistonExtendEvent e) {
        if (moves(e.getBlocks())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onRetract(BlockPistonRetractEvent e) {
        if (moves(e.getBlocks())) e.setCancelled(true);
    }

    private boolean moves(List<Block> blocks) {
        return blocks.stream().anyMatch(b ->
                b.getPistonMoveReaction() != PistonMoveReaction.BREAK && get(b) != null);
    }
}

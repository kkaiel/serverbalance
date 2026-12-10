package kr.nightbeam.serverbalance;

import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.event.entity.EntityPotionEffectEvent.Action;
import org.bukkit.event.entity.EntityPotionEffectEvent.Cause;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Iterator;
import java.util.List;
import java.util.Locale;

public final class ServerBalance extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("ServerBalance 1.0.4 enabled.");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("serverbalance")) {
            return false;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("serverbalance.admin")) {
                sender.sendMessage("§c권한이 없습니다.");
                return true;
            }
            reloadConfig();
            sender.sendMessage("§aServerBalance 설정을 다시 불러왔습니다.");
            return true;
        }
        sender.sendMessage("§e사용법: /serverbalance reload");
        return true;
    }

    // ---------------------------------------------------------------------
    // Explosions: reduce damage from non-creeper explosions only.
    // ---------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExplosionDamage(EntityDamageEvent event) {
        if (!getConfig().getBoolean("explosives.enabled", true)) {
            return;
        }

        EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause != EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                && cause != EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) {
            return;
        }

        if (getConfig().getBoolean("explosives.exclude-creepers", true)
                && event instanceof EntityDamageByEntityEvent byEntity
                && byEntity.getDamager() instanceof Creeper) {
            return;
        }

        double multiplier = getConfig().getDouble("explosives.damage-multiplier", 0.10);
        multiplier = Math.max(0.0, Math.min(1.0, multiplier));
        event.setDamage(event.getDamage() * multiplier);
    }

    // ---------------------------------------------------------------------
    // Banned item: Harming tipped arrows cannot be crafted, fired, or dispensed.
    // Existing arrows may remain in inventories, but cannot be used.
    // ---------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHarmingArrowShoot(EntityShootBowEvent event) {
        if (!getConfig().getBoolean("banned-items.harming-arrows", true)) {
            return;
        }
        ItemStack consumable = event.getConsumable();
        if (isHarmingArrow(consumable)) {
            event.setCancelled(true);
            if (event.getEntity() instanceof org.bukkit.entity.Player player) {
                player.sendMessage("§c고통의 물약 화살은 서버에서 사용할 수 없습니다.");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHarmingArrowCraft(PrepareItemCraftEvent event) {
        if (!getConfig().getBoolean("banned-items.harming-arrows", true)) {
            return;
        }
        if (isHarmingArrow(event.getInventory().getResult())) {
            event.getInventory().setResult(new ItemStack(Material.AIR));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHarmingArrowDispense(BlockDispenseEvent event) {
        if (!getConfig().getBoolean("banned-items.harming-arrows", true)) {
            return;
        }
        if (isHarmingArrow(event.getItem())) {
            event.setCancelled(true);
        }
    }

    private boolean isHarmingArrow(Arrow arrow) {
        PotionType baseType = arrow.getBasePotionType();
        if (baseType == PotionType.HARMING || baseType == PotionType.STRONG_HARMING) {
            return true;
        }
        return arrow.getCustomEffects().stream()
                .anyMatch(effect -> effect.getType().equals(PotionEffectType.INSTANT_DAMAGE));
    }

    private boolean isHarmingArrow(ItemStack item) {
        if (item == null || item.getType() != Material.TIPPED_ARROW
                || !(item.getItemMeta() instanceof PotionMeta meta)) {
            return false;
        }
        PotionType baseType = meta.getBasePotionType();
        if (baseType == PotionType.HARMING || baseType == PotionType.STRONG_HARMING) {
            return true;
        }
        return meta.getCustomEffects().stream()
                .anyMatch(effect -> effect.getType().equals(PotionEffectType.INSTANT_DAMAGE));
    }

    // ---------------------------------------------------------------------
    // Potions: cap effect durations at the moment potion-origin effects apply.
    // Instant effects (Instant Health / Instant Damage) are not durations.
    // ---------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPotionEffect(EntityPotionEffectEvent event) {
        if (!getConfig().getBoolean("potions.enabled", true)) {
            return;
        }

        PotionEffect incoming = event.getNewEffect();
        if (incoming == null || event.getAction() == Action.REMOVED) {
            return;
        }
        if (incoming.getType().isInstant()) {
            return;
        }

        Cause cause = event.getCause();
        // The source entity can be the shooter (or null), not the projectile.
        // Cause.ARROW is the reliable signal for tipped-arrow effects.
        boolean arrowEffect = cause == Cause.ARROW;
        boolean normalPotionEffect = cause == Cause.POTION_DRINK
                || cause == Cause.POTION_SPLASH
                || cause == Cause.AREA_EFFECT_CLOUD;

        if (!normalPotionEffect && !arrowEffect) {
            return;
        }

        if (arrowEffect && !getConfig().getBoolean("potions.tipped-arrows.enabled", true)) {
            return;
        }

        // Do not override an existing stronger/longer effect when vanilla itself
        // would not have replaced it.
        if (event.getAction() == Action.CHANGED && !event.isOverride()) {
            return;
        }

        int amplifier = incoming.getAmplifier();
        String path;
        if (arrowEffect) {
            path = amplifier <= 0
                    ? "potions.tipped-arrows.level-one-seconds"
                    : "potions.tipped-arrows.level-two-plus-seconds";
        } else {
            path = amplifier <= 0
                    ? "potions.normal.level-one-seconds"
                    : "potions.normal.level-two-plus-seconds";
        }

        int seconds = Math.max(1, getConfig().getInt(path, arrowEffect
                ? (amplifier <= 0 ? 2 : 1)
                : (amplifier <= 0 ? 20 : 10)));
        int cappedDuration = seconds * 20;

        LivingEntity target = event.getEntity();
        PotionEffect adjusted = new PotionEffect(
                incoming.getType(),
                cappedDuration,
                incoming.getAmplifier(),
                incoming.isAmbient(),
                incoming.hasParticles(),
                incoming.hasIcon()
        );
        Action action = event.getAction();

        // EntityPotionEffectEvent does not expose a setter for the proposed effect.
        // Cancel the original event, then apply the adjusted effect with PLUGIN cause
        // on the next tick. PLUGIN-origin effects are intentionally ignored above.
        event.setCancelled(true);
        getServer().getScheduler().runTask(this, () -> {
            if (!target.isValid() || target.isDead()) {
                return;
            }
            if (action == Action.CHANGED) {
                target.removePotionEffect(adjusted.getType());
            }
            target.addPotionEffect(adjusted);
        });
    }



    // ---------------------------------------------------------------------
    // Natural structure chest loot: remove enchanted books and enchanted gear.
    // Only vanilla chest loot tables are touched; Trial Chambers are excluded.
    // ---------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLootGenerate(LootGenerateEvent event) {
        if (!getConfig().getBoolean("loot.enabled", true)) {
            return;
        }

        String namespace = event.getLootTable().getKey().getNamespace();
        String path = event.getLootTable().getKey().getKey().toLowerCase(Locale.ROOT);

        if (!namespace.equals("minecraft") || !path.startsWith("chests/")) {
            return;
        }
        if (getConfig().getBoolean("loot.exclude-trial-chambers", true)
                && path.contains("trial_chambers")) {
            return;
        }

        boolean removeBooks = getConfig().getBoolean("loot.remove-enchanted-books", true);
        boolean removeItems = getConfig().getBoolean("loot.remove-enchanted-items", true);
        if (!removeBooks && !removeItems) {
            return;
        }

        List<ItemStack> loot = event.getLoot();
        Iterator<ItemStack> iterator = loot.iterator();
        while (iterator.hasNext()) {
            ItemStack item = iterator.next();
            if (item == null || item.getType().isAir()) {
                continue;
            }

            if (removeBooks && item.getType() == Material.ENCHANTED_BOOK) {
                iterator.remove();
                continue;
            }

            if (removeItems && hasEnchantments(item)) {
                iterator.remove();
            }
        }
    }

    private boolean hasEnchantments(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }
        if (meta.hasEnchants()) {
            return true;
        }
        return meta instanceof EnchantmentStorageMeta storageMeta
                && storageMeta.hasStoredEnchants();
    }

    // ---------------------------------------------------------------------
    // Durability caps: Elytra 100, Shield 50, Spears configurable by material.
    // Existing damage percentage is preserved when the cap is first applied.
    // A configured wooden spear durability of 0 is represented internally as
    // maxDamage=1 and is forced to break on its first durability-consuming use.
    // ---------------------------------------------------------------------

    private int getConfiguredSpearDurability(Material material) {
        return switch (material) {
            case WOODEN_SPEAR -> Math.max(0, getConfig().getInt("durability.spears.wooden", 0));
            case STONE_SPEAR -> Math.max(0, getConfig().getInt("durability.spears.stone", 1));
            case COPPER_SPEAR -> Math.max(0, getConfig().getInt("durability.spears.copper", 2));
            case IRON_SPEAR -> Math.max(0, getConfig().getInt("durability.spears.iron", 3));
            case GOLDEN_SPEAR -> Math.max(0, getConfig().getInt("durability.spears.golden", 4));
            case DIAMOND_SPEAR -> Math.max(0, getConfig().getInt("durability.spears.diamond", 5));
            case NETHERITE_SPEAR -> Math.max(0, getConfig().getInt("durability.spears.netherite", 6));
            default -> -1;
        };
    }

    private boolean isZeroDurabilityWoodenSpear(ItemStack item) {
        return item != null
                && item.getType() == Material.WOODEN_SPEAR
                && Math.max(0, getConfig().getInt("durability.spears.wooden", 0)) <= 0;
    }

    private void normalizeItem(ItemStack item) {
        if (item == null || item.getType().isAir()
                || !getConfig().getBoolean("durability.enabled", true)) {
            return;
        }

        int configuredSpearMax = getConfiguredSpearDurability(item.getType());
        int targetMax;
        if (item.getType() == Material.ELYTRA) {
            targetMax = Math.max(1, getConfig().getInt("durability.elytra-max-durability", 100));
        } else if (item.getType() == Material.SHIELD) {
            targetMax = Math.max(1, getConfig().getInt("durability.shield-max-durability", 50));
        } else if (configuredSpearMax >= 0) {
            // Zero means no usable durability: use a one-point internal cap,
            // then force the first durability-consuming use to break the spear.
            targetMax = Math.max(1, configuredSpearMax);
        } else {
            return;
        }

        ItemMeta rawMeta = item.getItemMeta();
        if (!(rawMeta instanceof Damageable meta)) {
            return;
        }

        int oldMax = meta.hasMaxDamage()
                ? meta.getMaxDamage()
                : item.getType().getMaxDurability();
        if (oldMax <= 0) {
            oldMax = targetMax;
        }

        // Already normalized to the current configured cap.
        if (meta.hasMaxDamage() && meta.getMaxDamage() == targetMax) {
            return;
        }

        int oldDamage = meta.hasDamageValue() ? meta.getDamage() : 0;
        double damageRatio = Math.max(0.0, Math.min(1.0, (double) oldDamage / oldMax));
        int newDamage = (int) Math.round(damageRatio * targetMax);
        if (newDamage >= targetMax) {
            newDamage = targetMax - 1;
        }

        meta.setMaxDamage(targetMax);
        if (oldDamage > 0) {
            meta.setDamage(newDamage);
        }
        item.setItemMeta(meta);
    }

    private void normalizeInventory(Inventory inventory) {
        if (inventory == null) {
            return;
        }
        ItemStack[] contents = inventory.getContents();
        boolean changed = false;
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack before = contents[slot];
            if (before == null || before.getType().isAir()) {
                continue;
            }
            ItemStack copy = before.clone();
            normalizeItem(copy);
            if (!copy.equals(before)) {
                contents[slot] = copy;
                changed = true;
            }
        }
        if (changed) {
            inventory.setContents(contents);
        }

        if (inventory instanceof PlayerInventory playerInventory) {
            normalizeArray(playerInventory.getArmorContents(), playerInventory::setArmorContents);
            normalizeArray(playerInventory.getExtraContents(), playerInventory::setExtraContents);
        }
    }

    private void normalizeArray(ItemStack[] contents, java.util.function.Consumer<ItemStack[]> setter) {
        if (contents == null) {
            return;
        }
        boolean changed = false;
        for (int i = 0; i < contents.length; i++) {
            if (contents[i] == null || contents[i].getType().isAir()) {
                continue;
            }
            ItemStack copy = contents[i].clone();
            normalizeItem(copy);
            if (!copy.equals(contents[i])) {
                contents[i] = copy;
                changed = true;
            }
        }
        if (changed) {
            setter.accept(contents);
        }
    }

    private void normalizePlayer(PlayerInventory inventory) {
        normalizeInventory(inventory);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        normalizePlayer(event.getPlayer().getInventory());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        normalizePlayer(event.getPlayer().getInventory());
    }

    @EventHandler
    public void onInventoryOpen(InventoryOpenEvent event) {
        normalizeInventory(event.getInventory());
        if (event.getPlayer() instanceof org.bukkit.entity.Player player) {
            normalizePlayer(player.getInventory());
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        normalizeItem(event.getCurrentItem());
        normalizeItem(event.getCursor());
        getServer().getScheduler().runTask(this, () -> {
            normalizeInventory(event.getInventory());
            if (event.getWhoClicked() instanceof org.bukkit.entity.Player player) {
                normalizePlayer(player.getInventory());
            }
        });
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        getServer().getScheduler().runTask(this, () -> {
            normalizeInventory(event.getInventory());
            if (event.getWhoClicked() instanceof org.bukkit.entity.Player player) {
                normalizePlayer(player.getInventory());
            }
        });
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent event) {
        Item item = event.getItem();
        ItemStack stack = item.getItemStack().clone();
        normalizeItem(stack);
        item.setItemStack(stack);
    }

    @EventHandler
    public void onItemSpawn(ItemSpawnEvent event) {
        Item item = event.getEntity();
        ItemStack stack = item.getItemStack().clone();
        normalizeItem(stack);
        item.setItemStack(stack);
    }

    @EventHandler
    public void onInventoryMove(InventoryMoveItemEvent event) {
        ItemStack moving = event.getItem().clone();
        normalizeItem(moving);
        event.setItem(moving);
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getHand() == null) {
            return;
        }
        PlayerInventory inventory = event.getPlayer().getInventory();
        if (event.getHand() == org.bukkit.inventory.EquipmentSlot.HAND) {
            ItemStack held = inventory.getItemInMainHand().clone();
            normalizeItem(held);
            inventory.setItemInMainHand(held);
        } else if (event.getHand() == org.bukkit.inventory.EquipmentSlot.OFF_HAND) {
            ItemStack held = inventory.getItemInOffHand().clone();
            normalizeItem(held);
            inventory.setItemInOffHand(held);
        }
    }

    @EventHandler
    public void onPlayerItemDamage(PlayerItemDamageEvent event) {
        // Wooden spear is configured as 0 durability: it breaks on the first
        // action that would consume durability, while still allowing that action.
        if (getConfig().getBoolean("durability.enabled", true)
                && isZeroDurabilityWoodenSpear(event.getItem())) {
            event.setDamage(1);
        }
        normalizeItem(event.getItem());
        normalizePlayer(event.getPlayer().getInventory());
    }

    @EventHandler
    public void onHeldSlotChange(PlayerItemHeldEvent event) {
        PlayerInventory inventory = event.getPlayer().getInventory();
        ItemStack held = inventory.getItem(event.getNewSlot());
        if (held != null) {
            held = held.clone();
            normalizeItem(held);
            inventory.setItem(event.getNewSlot(), held);
        }
    }

    @EventHandler
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        ItemStack main = event.getMainHandItem();
        ItemStack off = event.getOffHandItem();
        if (main != null) {
            main = main.clone();
            normalizeItem(main);
            event.setMainHandItem(main);
        }
        if (off != null) {
            off = off.clone();
            normalizeItem(off);
            event.setOffHandItem(off);
        }
    }
}

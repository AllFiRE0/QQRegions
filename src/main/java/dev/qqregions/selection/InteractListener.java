package dev.qqregions.selection;

import dev.qqregions.QQRegions;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerAttemptPickupItemEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/**
 * Слушатели интерактивной сессии выделения:
 * хотбар свободен (действия - кликом кнопкой в руке и ПКМ/ЛКМ по воздуху),
 * в select-режиме колесо двигает активную точку, ЛКМ пустой рукой меняет точку,
 * команды из protect-списка блокируются, чат - имя региона.
 */
public class InteractListener implements Listener {

    private final QQRegions plugin;
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    public InteractListener(QQRegions plugin) {
        this.plugin = plugin;
    }

    private InteractSession session(Player p) {
        return plugin.selections().session(p);
    }

    private NamespacedKey buttonKey() {
        return new NamespacedKey(plugin, InteractSession.BTN_TAG_KEY);
    }

    /** Возвращает id кнопки ("create"|"select"|"reset"|"cancel") или null, если предмет не кнопка. */
    private String buttonId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(buttonKey(), PersistentDataType.STRING);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onItemHeld(PlayerItemHeldEvent e) {
        InteractSession s = session(e.getPlayer());
        if (s == null) {
            return;
        }
        int prev = e.getPreviousSlot();
        int next = e.getNewSlot();
        if (!s.isSelectingMode()) {
            plugin.dbg("hotbar slot: " + e.getPlayer().getName() + " -> " + next);
            return;
        }
        // Определяем направление и число "щелчков" колеса по разнице слотов.
        // Bukkit при быстром прокручивании шлёт ОДНО событие с разницей > 1
        // (промежуточные слоты пропускаются), поэтому ориентируемся на дельту.
        int delta = (next - prev + 9) % 9;      // 0..8
        boolean scrollUp;
        int steps;
        if (delta <= 4) {
            scrollUp = true;
            steps = delta;
        } else {
            scrollUp = false;
            steps = 9 - delta;
        }
        // В select-режиме колесо двигает точку, слот не меняем.
        e.setCancelled(true);
        if (steps >= 1) {
            s.onWheel(scrollUp, steps);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onAnimation(PlayerAnimationEvent e) {
        InteractSession s = session(e.getPlayer());
        if (s == null || e.getAnimationType() != PlayerAnimationType.ARM_SWING) {
            return;
        }
        // ЛКМ кнопкой = её действие; ЛКМ пустой рукой = смена активной точки.
        if (buttonId(e.getPlayer().getInventory().getItemInMainHand()) == null) {
            s.onSwing();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        InteractSession s = session(e.getPlayer());
        if (s == null) {
            return;
        }
        Action a = e.getAction();
        if (a == Action.LEFT_CLICK_AIR || a == Action.RIGHT_CLICK_AIR
                || a == Action.LEFT_CLICK_BLOCK || a == Action.RIGHT_CLICK_BLOCK) {
            String id = buttonId(e.getPlayer().getInventory().getItemInMainHand());
            if (id != null) {
                boolean rightClick = a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK;
                Block clicked = e.getClickedBlock();
                s.runButton(id, rightClick, clicked);
            }
        }
        if (e.getHand() == EquipmentSlot.HAND) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onChat(AsyncChatEvent e) {
        InteractSession s = session(e.getPlayer());
        if (s == null || !s.isPrompting()) {
            return;
        }
        e.setCancelled(true);
        String text = LEGACY.serialize(e.message());
        plugin.getServer().getScheduler().runTask(plugin, () -> s.tryCreate(text));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        InteractSession s = session(e.getPlayer());
        if (s == null) {
            return;
        }
        String cmd = e.getMessage().substring(1).toLowerCase();
        for (String blocked : plugin.config().blockedCommands()) {
            if (blocked.isEmpty()) {
                continue;
            }
            if (cmd.equals(blocked) || cmd.startsWith(blocked + " ")) {
                e.setCancelled(true);
                plugin.lang().send(e.getPlayer(), "select.command-blocked", "cmd", e.getMessage());
                plugin.dbg("blocked command '" + e.getMessage() + "' by " + e.getPlayer().getName());
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrop(PlayerDropItemEvent e) {
        if (session(e.getPlayer()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPickup(PlayerAttemptPickupItemEvent e) {
        if (session(e.getPlayer()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (session(e.getPlayer()) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInvClick(org.bukkit.event.inventory.InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player p && session(p) != null) {
            e.setCancelled(true);
        }
    }

    // ---------- аварийные выходы из сессии ----------

    /** Урон с причиной, которая по конфигу прерывает сессию
     *  (interactive.damage.cancel-causes; пусто = любая причина).
     *  Уже отменённый/заблокированный урон сессию НЕ трогает. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent e) {
        if (e.isCancelled() || !(e.getEntity() instanceof Player p)) {
            return;
        }
        if (!plugin.selections().hasAny(p)
                || !plugin.config().sessionDamageCancels(e.getCause())) {
            return;
        }
        // Причина отмены: входящий урон игроку в активной сессии (interactive.damage.cancel-causes).
        plugin.dbg("session reset by damage (" + e.getCause() + ") to " + p.getName());
        plugin.selections().endSession(p);
    }

    /** Нанесён урон ДРУГОМУ ИГРОКУ - у атакующего сессия закрывается, если
     *  причина урона не исключена через cancel-causes. Заблокированный
    @EventHandler(ignoreCancelled = true)
    public void onDamageDealt(EntityDamageByEntityEvent e) {
        Player p = attackingPlayer(e);
        if (p == null || !(e.getEntity() instanceof Player)
                || !plugin.selections().hasAny(p)
                || !plugin.config().sessionDamageCancels(e.getCause())) {
            return;
        }
        // Причина отмены: игрок в сессии нанёс урон другому игроку (PvP) при включённой отмене по cause.
        plugin.dbg("session reset by pvp (" + e.getCause() + "): " + p.getName());
        plugin.selections().endSession(p);
    }

    /** Защита игрока в сессии: точные причины (block-causes), входящий урон
     *  от мобов (block-mob-damage) и от игроков (block-player-damage).
     *  Старый protect-from-damage работает как fallback для этих ключей. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onProtectDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)
                || !plugin.selections().hasAny(p)) {
            return;
        }
        dev.qqregions.config.Config cfg = plugin.config();
        boolean block = cfg.sessionBlocksDamage(e.getCause());
        if (!block && e instanceof EntityDamageByEntityEvent by) {
            if (cfg.sessionBlockPlayerDamage() && attackingPlayer(by) != null) {
                block = true;
            } else if (cfg.sessionBlockMobDamage() && mobDamager(by)) {
                block = true;
            }
        }
        if (block) {
            e.setCancelled(true);
            plugin.dbg("session damage blocked (" + e.getCause() + ") for " + p.getName());
        }
    }

    /** Игрок в сессии сам не наносит урон игрокам/мобам, если включено
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDealProtectDamage(EntityDamageByEntityEvent e) {
        Player p = attackingPlayer(e);
        if (p == null || !plugin.selections().hasAny(p)) {
            return;
        }
        dev.qqregions.config.Config cfg = plugin.config();
        boolean block = e.getEntity() instanceof Player
                ? cfg.sessionBlockDealPlayerDamage()
                : (e.getEntity() instanceof Mob && cfg.sessionBlockDealMobDamage());
        if (block) {
            e.setCancelled(true);
            plugin.dbg("session outgoing damage blocked for " + p.getName());
        }
    }

    /** mobs-ignore-player: мобы не нацеливаются на игрока в сессии.
     *  Уже нацелившихся добивает InteractSession.update (раз в секунду). */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onTarget(EntityTargetEvent e) {
        if (!plugin.config().sessionMobsIgnorePlayer()) {
            return;
        }
        if (e.getTarget() instanceof Player p && plugin.selections().hasAny(p)) {
            e.setCancelled(true);
        }
    }

    /** Телепорт во время сессии. block-teleport запрещает эндер-жемчуг/хорус
     *  (сессия продолжается). cancel-on-teleport корректно закрывает сессию:
     *  инвентарь возвращается ДО телепорта, выделение сбрасывается. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        if (plugin.selections().session(p) == null) {
            return;
        }
        dev.qqregions.config.Config cfg = plugin.config();
        boolean itemTeleport = e.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                || e.getCause() == PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT;
        if (cfg.sessionBlockTeleport() && itemTeleport) {
            e.setCancelled(true);
            plugin.lang().send(p, "select.teleport-blocked");
            plugin.dbg("session teleport blocked (" + e.getCause() + ") for " + p.getName());
            return;
        }
        if (cfg.sessionCancelOnTeleport() && !plugin.menus().isOwnTeleport(p.getUniqueId())) {
            // Причина отмены: телепорт во время сессии (interactive.damage.cancel-on-teleport).
            plugin.dbg("session reset by teleport (" + e.getCause() + "): " + p.getName());
            plugin.selections().endSession(p);
        }
    }

    /** Игрок, нанёсший урон напрямую или снарядом; null - не игрок. */
    private static Player attackingPlayer(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player p) {
            return p;
        }
        if (e.getDamager() instanceof Projectile proj
                && proj.getShooter() instanceof Player p) {
            return p;
        }
        return null;
    }

    /** Урон нанесён мобом (напрямую или его снарядом). */
    private static boolean mobDamager(EntityDamageByEntityEvent e) {
        if (attackingPlayer(e) != null) {
            return false;
        }
        if (e.getDamager() instanceof Projectile proj) {
            return proj.getShooter() instanceof LivingEntity;
        }
        return e.getDamager() instanceof LivingEntity;
    }

    /** Смерть - сессия закрывается, выделение сбрасывается.
     *  Настоящие вещи при этом НЕ подлежат «защите»: при обычной смерти
     *  (keepInventory=false) они выпадают из игрока, как обычно; при
     *  keepInventory=true остаются в инвентаре. Иначе игроки стали бы
     *  входить в сессию перед боем, чтобы застраховать вещи от смерти. */
    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getPlayer();
        String uuid = p.getUniqueId().toString();
        // Причина отмены: смерть игрока во время сессии (инвентарь восстановится/дропнется ниже по правилам).
        plugin.selections().endSession(p);
        if (!plugin.store().has(uuid)) {
            return;
        }
        if (e.getKeepInventory()) {
            // keepInventory=true: вещи не выпадают, возвращаем в инвентарь.
            if (plugin.store().restore(uuid, p)) {
                plugin.dbg("death during session (keepInventory): inventory restored, " + p.getName());
            }
        } else {
            // обычная смерть: настоящие вещи выпадают как обычно (кнопки убраны).
            plugin.store().spillToDrops(uuid, e);
            plugin.dbg("death during session: real items dropped, " + p.getName());
        }
    }

    /** Кик - сессия закрывается, инвентарь восстанавливается. */
    @EventHandler
    public void onKick(PlayerKickEvent e) {
        // Причина отмены: игрок был кикнут во время активной сессии/выделения.
        plugin.selections().endSession(e.getPlayer());
    }

    // ---------- восстановление инвентаря из дискового снимка ----------

    /** Вход на сервер (например, после рестарта/краша посреди сессии):
     *  незакрытый снимок инвентаря возвращается игроку. */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        restoreIfNeeded(e.getPlayer());
    }

    /** Респавн - страховка: если снимок по какой-то причине не был обработан
     *  в onDeath (крэш между событиями), вернём его здесь как фолбэк. */
    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        restoreIfNeeded(e.getPlayer());
    }

    private void restoreIfNeeded(Player p) {
        String uuid = p.getUniqueId().toString();
        if (!plugin.store().has(uuid)) {
            return;
        }
        // Причина отмены перед restore: на диске остался snapshot инвентаря после прошлого аварийного выхода сессии.
        plugin.selections().endSession(p);
        if (plugin.store().restore(uuid, p)) {
            plugin.lang().send(p, "select.inventory-restored");
            plugin.dbg("inventory restored from disk snapshot: " + p.getName());
        } else {
            plugin.dbg("inventory restore FAILED for " + p.getName() + " (repeated later on next join/respawn)");
        }
    }
}

package dev.qqregions.listener;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.flags.StateFlag;
import dev.qqregions.QQRegions;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;

/**
 * Флаг monsters-spawning: запрещает ЕСТЕСТВЕННЫЙ спавн враждебных монстров
 * в регионах, где флаг = deny. Мирные мобы не затрагиваются. Спавнеры,
 * рассадники, яйца и команды призыва разрешены всегда.
 */
public class MonsterSpawnListener implements Listener {

    private final QQRegions plugin;

    public MonsterSpawnListener(QQRegions plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        StateFlag flag = plugin.wg().monstersSpawningFlag();
        if (flag == null) {
            return;
        }
        // Только враждебные монстры. Мирные мобы никогда не блокируются.
        if (!(e.getEntity() instanceof org.bukkit.entity.Monster)) {
            return;
        }
        // Разрешённые источники: спавнеры, рассадники, яйца, команды призыва.
        if (isAllowedReason(e.getSpawnReason())) {
            return;
        }
        // По ТЗ блокируем естественный спавн.
        if (e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.NATURAL) {
            return;
        }
        try {
            StateFlag.State state = WorldGuard.getInstance().getPlatform().getRegionContainer()
                    .createQuery()
                    .queryState(BukkitAdapter.adapt(e.getLocation()), (com.sk89q.worldguard.LocalPlayer) null, flag);
            if (state == StateFlag.State.DENY) {
                e.setCancelled(true);
            }
        } catch (Throwable ignored) {
            // Не ломаем спавн при ошибке проверки флага.
        }
    }

    private static boolean isAllowedReason(CreatureSpawnEvent.SpawnReason reason) {
        if (reason == null) {
            return false;
        }
        switch (reason.name()) {
            case "SPAWNER":
            case "TRIAL_SPAWNER":
            case "SPAWN_EGG":
            case "DISPENSE_EGG":
            case "COMMAND":
                return true;
            default:
                return false;
        }
    }
}
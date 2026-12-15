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
 * Обработчик кастомного флага monsters-spawning (QQRegions/WorldGuard).
 *
 * Логика:
 * - если флаг не зарегистрирован или не deny в регионе — ничего не делаем;
 * - если причина спавна в allow-reasons (спавнеры/яйца/команды и т.п.) — не блокируем;
 * - если причина спавна не в deny-reasons (по умолчанию только NATURAL) — не блокируем;
 * - блокируем только сущности, которые считаются "монстрами" для этого флага:
 *   обычные Monster (если включено) + extra-entity-types из config.yml (например PHANTOM).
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

        final String reasonName = e.getSpawnReason() == null ? "" : e.getSpawnReason().name();
        final java.util.Set<String> allowReasons = plugin.config().monstersSpawningAllowReasons();
        if (allowReasons.contains(reasonName)) {
            // Разрешённые источники (спавнер/яйцо/команда/и т.д.) не должны ломаться этим флагом.
            return;
        }

        final java.util.Set<String> denyReasons = plugin.config().monstersSpawningDenyReasons();
        if (!denyReasons.isEmpty() && !denyReasons.contains(reasonName)) {
            // По умолчанию блокируем только NATURAL; остальные причины не трогаем.
            return;
        }

        boolean isMonster = (e.getEntity() instanceof org.bukkit.entity.Monster)
                && plugin.config().monstersSpawningIncludeMonsters();
        boolean isExtraType = plugin.config().monstersSpawningExtraEntityTypes()
                .contains(e.getEntityType().name());
        if (!isMonster && !isExtraType) {
            return;
        }

        try {
            StateFlag.State state = WorldGuard.getInstance().getPlatform().getRegionContainer()
                    .createQuery()
                    .queryState(BukkitAdapter.adapt(e.getLocation()), (com.sk89q.worldguard.LocalPlayer) null, flag);
            if (state == StateFlag.State.DENY) {
                // monsters-spawning=deny: отменяем только настроенные natural/extra спавны.
                e.setCancelled(true);
            }
        } catch (Throwable ignored) {
            // Не ломаем спавн, если WG/регион недоступны в момент события.
        }
    }
}
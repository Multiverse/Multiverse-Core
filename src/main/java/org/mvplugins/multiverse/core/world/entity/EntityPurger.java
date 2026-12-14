package org.mvplugins.multiverse.core.world.entity;

import com.dumptruckman.minecraft.util.Logging;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.SpawnCategory;
import org.jvnet.hk2.annotations.Service;
import org.mvplugins.multiverse.core.utils.Schedulers;
import org.mvplugins.multiverse.core.world.LoadedMultiverseWorld;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

@Service
public final class EntityPurger {

    public int purgeEntities(LoadedMultiverseWorld world) {
        return purgeEntitiesWithCondition(world, entity -> !world.getEntitySpawnConfig().shouldAllowSpawn(entity));
    }

    public int purgeEntities(LoadedMultiverseWorld world, SpawnCategory spawnCategory) {
        return purgeEntitiesWithCondition(world, entity -> entity.getSpawnCategory().equals(spawnCategory));
    }

    public int purgeEntities(LoadedMultiverseWorld world, SpawnCategory... spawnCategories) {
        Set<SpawnCategory> spawnCategoriesSet = Set.of(spawnCategories);
        return purgeEntitiesWithCondition(world, entity -> spawnCategoriesSet.contains(entity.getSpawnCategory()));
    }

    public int purgeAllEntities(LoadedMultiverseWorld world) {
        return purgeEntitiesWithCondition(world, entity -> true);
    }

    /**
     * Selects the entities to remove and hands each removal to the region thread that owns it.
     *
     * <p>The original implementation hopped to a region thread once per entity and waited for every
     * hop. On a busy server that serialised thousands of cross-thread round trips behind one
     * command, stalling the caller and the region scheduler. Here the selection happens once and
     * each removal is scheduled independently, so the platform runs them in parallel on the regions
     * that own them.</p>
     *
     * @param world     The world to purge.
     * @param condition The predicate deciding which entities go.
     * @return The number of entities selected for removal.
     */
    private int purgeEntitiesWithCondition(LoadedMultiverseWorld world, Predicate<Entity> condition) {
        List<Entity> candidates = selectCandidates(world, condition);
        int removed = 0;
        for (Entity entity : candidates) {
            if (scheduleRemoval(entity)) {
                removed++;
            }
        }
        if (!candidates.isEmpty()) {
            Logging.finer("Purging %d of %d matching entities in world '%s'",
                    removed, candidates.size(), world.getName());
        }
        return removed;
    }

    /**
     * Snapshots the matching entities of the world into a plain list.
     *
     * <p>The snapshot is taken on the calling thread: the enumeration is a read-only pass over the
     * world's entity lookup, and copying it keeps a concurrent region thread from changing it under
     * us. If the lookup rejects the access the purge is abandoned rather than failing halfway.</p>
     *
     * @param world     The world to enumerate.
     * @param condition The predicate deciding which entities go.
     * @return The matching entities; empty when the world is unloaded or the lookup failed.
     */
    private List<Entity> selectCandidates(LoadedMultiverseWorld world, Predicate<Entity> condition) {
        return world.getBukkitWorld()
                .map(bukkitWorld -> {
                    try {
                        return bukkitWorld.getEntities().stream()
                                .filter(entity -> !(entity instanceof Player))
                                .filter(condition)
                                .toList();
                    } catch (RuntimeException e) {
                        Logging.warning("Could not enumerate entities of world '%s' safely: %s",
                                world.getName(), e.getMessage());
                        return List.<Entity>of();
                    }
                })
                .getOrElse(List::of);
    }

    /**
     * Hands an entity's removal to its owning region thread.
     *
     * @param entity The entity to remove.
     * @return True when the removal was handed over.
     */
    private boolean scheduleRemoval(Entity entity) {
        try {
            Schedulers.onEntity(entity, () -> {
                // The entity may have been removed by the time the region thread runs the task.
                if (entity.isValid()) {
                    entity.remove();
                }
            });
            return true;
        } catch (RuntimeException e) {
            Logging.fine("Could not remove purged entity %s: %s", entity.getType(), e.getMessage());
            return false;
        }
    }
}

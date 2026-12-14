package org.mvplugins.multiverse.core.utils;

import com.dumptruckman.minecraft.util.Logging;
import io.vavr.control.Option;
import jakarta.inject.Inject;
import org.bukkit.Server;
import org.jetbrains.annotations.NotNull;
import org.jvnet.hk2.annotations.Service;

import java.lang.reflect.Field;

/**
 * Defers action that cannot be done during world tick.
 */
@Service
public final class WorldTickDeferrer {

    private final Option<Object> console;
    private final Option<Field> isIteratingOverLevelsMethod;

    @Inject
    WorldTickDeferrer(@NotNull Server server) {
        this.console = ReflectHelper.tryGetMethod(server.getClass(), "getServer")
                .onFailure(throwable -> Logging.fine("Unable to find getServer method."))
                .flatMap(getServerMethod -> ReflectHelper.tryInvokeMethod(server, getServerMethod))
                .onFailure(throwable -> Logging.fine("Unable to find console."))
                .toOption();
        this.isIteratingOverLevelsMethod = console.toTry()
                .map(Object::getClass)
                .flatMap(consoleClazz -> ReflectHelper.tryGetField(consoleClazz, "isIteratingOverLevels"))
                .onFailure(throwable -> Logging.fine("Unable to find isIteratingOverLevels field."))
                .toOption();
    }

    /**
     * Defer action that cannot be done during world tick if needed.
     * 
     * @param action The action to defer
     */
    public void deferWorldTick(Runnable action) {
        if (!isIteratingOverLevels()) {
            action.run();
            return;
        }
        Logging.fine("Deferring world tick...");
        Schedulers.delayed(1L, action);
    }

    /**
     * Check if the server is currently doing a world tick.
     *
     * @return True if the server is currently doing a world tick
     */
    private boolean isIteratingOverLevels() {
        return isIteratingOverLevelsMethod
                .flatMap(field -> console
                        .flatMap(c -> ReflectHelper.tryGetFieldValue(c, field, Boolean.class).toOption()))
                .getOrElse(false);
    }
}

package com.github.lutzluca.btrbz.core.config;

import com.github.lutzluca.btrbz.BtrBz;
import com.github.lutzluca.btrbz.core.alert.Alert;
import com.github.lutzluca.btrbz.core.alert.ReachedAlert;
import com.github.lutzluca.btrbz.data.IndexedProduct;
import dev.isxander.yacl3.config.v2.api.ConfigClassHandler;
import dev.isxander.yacl3.config.v2.api.serializer.GsonConfigSerializerBuilder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import lombok.extern.slf4j.Slf4j;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

@Slf4j
public final class ConfigStore {

    private static final long SAVE_DEBOUNCE_MS = 250L;

    private final Path path;
    private final ConfigClassHandler<Config> handler;
    private final boolean debounced;
    private final @Nullable ScheduledExecutorService debounceScheduler;
    private final Executor flushExecutor;
    private final Object saveLock = new Object();
    private final Object ioLock = new Object();
    private boolean dirty;
    private long scheduledGeneration;
    private volatile boolean saveBlocked;
    private volatile String saveBlockedReason = "";
    private volatile boolean loggedBlockedSave;
    private @Nullable ScheduledFuture<?> pendingSave;

    public ConfigStore(Path path) {
        this(path, false);
    }

    ConfigStore(Path path, boolean debounced) {
        this(
            path,
            debounced
                ? Executors.newSingleThreadScheduledExecutor(runnable -> {
                    var thread = new Thread(runnable, "btrbz-config-debounce");
                    thread.setDaemon(true);
                    return thread;
                })
                : null,
            ConfigStore::runOnClientThread);
    }

    ConfigStore(
        Path path,
        @Nullable ScheduledExecutorService debounceScheduler,
        Executor flushExecutor
    ) {
        Objects.requireNonNull(path, "path cannot be null");
        this.path = path;
        this.debounced = debounceScheduler != null;
        this.debounceScheduler = debounceScheduler;
        this.flushExecutor = Objects.requireNonNull(flushExecutor, "flushExecutor cannot be null");
        this.handler = ConfigClassHandler
            .createBuilder(Config.class)
            .serializer(config -> GsonConfigSerializerBuilder
                .create(config)
                .appendGsonBuilder(builder -> builder
                    .registerTypeAdapter(Alert.class, new Alert.GsonAdapter())
                    .registerTypeAdapter(ReachedAlert.class, new ReachedAlert.GsonAdapter())
                    .registerTypeAdapter(IndexedProduct.class, new IndexedProduct.GsonAdapter()))
                .setPath(path)
                .build())
            .build();
    }

    public static ConfigStore get() {
        return Production.INSTANCE;
    }

    ConfigClassHandler<Config> handler() {
        return this.handler;
    }

    public Config config() {
        return this.handler.instance();
    }

    public boolean load() {
        boolean loaded;
        synchronized (this.ioLock) {
            var status = LegacyProfileConfigMigrator.migrateIfNeeded(this.path);
            boolean migrationFailed = status == LegacyProfileConfigMigrator.MigrationStatus.Failed;
            this.saveBlocked = migrationFailed;
            this.saveBlockedReason = migrationFailed ? "legacy migration failed" : "";
            this.loggedBlockedSave = false;
            if (migrationFailed) {
                log.warn(
                    "Legacy config migration failed for {}; skipping load and disabling saves to preserve settings",
                    this.path);
                return false;
            }
            boolean existedBeforeLoad = Files.exists(this.path);
            loaded = this.handler.load();
            if (!loaded && existedBeforeLoad) {
                this.saveBlocked = true;
                this.saveBlockedReason = "loading existing config failed";
            }
        }
        if (loaded) {
            log.info("Successfully loaded config");
        } else if (this.saveBlocked) {
            log.warn(
                "Failed to load existing config at {}; disabling saves to preserve recoverable settings",
                this.path);
        } else {
            log.warn("Failed to load config");
        }
        return loaded;
    }

    public void save() {
        if (this.saveBlocked) {
            this.warnSaveBlockedOnce();
            return;
        }
        if (!this.debounced || this.debounceScheduler == null) {
            log.trace("Saving config");
            synchronized (this.ioLock) {
                this.handler.save();
            }
            return;
        }
        synchronized (this.saveLock) {
            this.dirty = true;
            if (this.pendingSave == null) {
                long generation = ++this.scheduledGeneration;
                this.pendingSave = this.debounceScheduler.schedule(
                    () -> this.dispatchDebouncedFlush(generation),
                    SAVE_DEBOUNCE_MS,
                    TimeUnit.MILLISECONDS);
            }
        }
    }

    /** Immediately writes any pending debounced config changes on the calling thread. */
    public void flushSync() {
        boolean shouldSave;
        synchronized (this.saveLock) {
            if (this.pendingSave != null) {
                this.pendingSave.cancel(false);
                this.pendingSave = null;
            }
            shouldSave = this.dirty;
            this.dirty = false;
        }
        if (shouldSave) {
            if (this.saveBlocked) {
                this.warnSaveBlockedOnce();
                return;
            }
            log.trace("Flushing config synchronously");
            synchronized (this.ioLock) {
                this.handler.save();
            }
        }
    }

    private void dispatchDebouncedFlush(long generation) {
        synchronized (this.saveLock) {
            if (this.scheduledGeneration == generation) {
                this.pendingSave = null;
            }
        }
        this.flushExecutor.execute(this::flushIfDirty);
    }

    private static void runOnClientThread(Runnable task) {
        var client = Minecraft.getInstance();
        if (client != null) {
            client.execute(task);
        } else {
            task.run();
        }
    }

    private void flushIfDirty() {
        boolean shouldSave;
        synchronized (this.saveLock) {
            shouldSave = this.dirty;
            this.dirty = false;
            if (this.pendingSave != null) {
                this.pendingSave.cancel(false);
                this.pendingSave = null;
            }
        }
        if (shouldSave) {
            if (this.saveBlocked) {
                this.warnSaveBlockedOnce();
                return;
            }
            log.trace("Saving debounced config");
            synchronized (this.ioLock) {
                this.handler.save();
            }
        }
    }

    private void warnSaveBlockedOnce() {
        if (!this.loggedBlockedSave) {
            this.loggedBlockedSave = true;
            log.warn("Skipping config save for {} because {}", this.path, this.saveBlockedReason);
        }
    }

    /** Saves immediately only when the updater reports a state change. */
    public boolean updateIfChanged(Predicate<Config> updater) {
        boolean changed = updater.test(this.config());
        if (changed) {
            this.save();
        }
        return changed;
    }

    // Constructing an independent store must not resolve the Fabric config directory.
    private static final class Production {
        private static final ConfigStore INSTANCE = new ConfigStore(
            FabricLoader
                .getInstance()
                .getConfigDir()
                .resolve(BtrBz.MOD_ID + ".json"),
            true);
    }
}

package com.github.lutzluca.btrbz.core.widgets.presets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Nullable;

/** Durable profile-scoped quantity preset data. */
public final class OrderPresetsData {
    public List<Integer> defaultVolumes = new ArrayList<>();

    public OrderPresetsData() {}

    public OrderPresetsData(List<Integer> defaultVolumes) {
        this.defaultVolumes = new ArrayList<>(Objects.requireNonNull(defaultVolumes, "defaultVolumes"));
    }

    public List<Integer> volumes() {
        if (this.defaultVolumes == null) {
            this.defaultVolumes = new ArrayList<>();
        }
        return this.defaultVolumes;
    }

    public OrderPresetsData copy() {
        return new OrderPresetsData(this.volumes());
    }

    public boolean sameContent(@Nullable OrderPresetsData other) {
        if (other == null) {
            return false;
        }
        return this.volumes().equals(other.volumes());
    }
}

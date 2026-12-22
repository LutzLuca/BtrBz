package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.data.IndexedProduct;

/** The fully resolved values captured when an alert is saved. */
public record AlertDefinition(long timestamp, IndexedProduct product, AlertCondition condition) {

    public AlertResult<AlertDefinition> validate() {
        if (this.timestamp < 0) {
            return AlertResult.err("Alert capture time must not be negative");
        }
        if (this.product == null) {
            return AlertResult.err("Select a Bazaar item");
        }
        if (this.condition == null) {
            return AlertResult.err("An alert condition is required");
        }
        return this.condition.validate().map(_ -> this);
    }
}

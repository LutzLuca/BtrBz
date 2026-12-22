package com.github.lutzluca.btrbz.core.alert;

import com.github.lutzluca.btrbz.core.alert.AlertType.PriceSource;
import com.github.lutzluca.btrbz.data.BazaarData.MarketPrices;

public sealed interface PriceExpression permits PriceExpression.Literal,
    PriceExpression.Reference,
    PriceExpression.Binary {

    AlertResult<Double> evaluate(MarketPrices prices);

    default AlertResult<Double> resolve(MarketPrices prices) {
        return this.evaluate(prices).flatMap(value -> {
            if (!Double.isFinite(value) || value <= 0.0) {
                return AlertResult.err("Price expression must resolve to a finite positive value");
            }
            return AlertResult.ok(value);
        });
    }

    record Literal(double value) implements PriceExpression {

        @Override
        public AlertResult<Double> evaluate(MarketPrices prices) {
            return AlertResult.ok(this.value);
        }
    }

    record Reference(PriceSource source) implements PriceExpression {

        @Override
        public AlertResult<Double> evaluate(MarketPrices prices) {
            if (this.source == null) {
                return AlertResult.err("Price reference is missing");
            }
            return this.source
                .price(prices)
                .map(AlertResult::ok)
                .orElseGet(() -> AlertResult.err(this.source.label() + " is currently unavailable"));
        }
    }

    record Binary(PriceExpression left, BinaryOperator operator, PriceExpression right)
        implements PriceExpression {

        @Override
        public AlertResult<Double> evaluate(MarketPrices prices) {
            if (this.left == null || this.operator == null || this.right == null) {
                return AlertResult.err("Price expression is incomplete");
            }
            return this.left
                .evaluate(prices)
                .flatMap(leftValue -> this.right
                    .evaluate(prices)
                    .map(rightValue -> this.operator.apply(leftValue, rightValue)));
        }
    }

    enum BinaryOperator {
        Add,
        Subtract,
        Multiply,
        Divide;

        public double apply(double left, double right) {
            return switch (this) {
                case Add -> left + right;
                case Subtract -> left - right;
                case Multiply -> left * right;
                case Divide -> left / right;
            };
        }
    }
}

package com.github.lutzluca.btrbz.core.alert;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

public sealed interface AlertResult<T> permits AlertResult.Ok, AlertResult.Err {

    record Ok<T>(T value) implements AlertResult<T> {
        public Ok {
            Objects.requireNonNull(value, "value");
        }
    }

    record Err<T>(String message) implements AlertResult<T> {
        public Err {
            if (message == null || message.isBlank()) {
                throw new IllegalArgumentException("Alert error message must not be blank");
            }
        }
    }

    static <T> AlertResult<T> ok(T value) {
        return new Ok<>(value);
    }

    static <T> AlertResult<T> err(String message) {
        return new Err<>(message);
    }

    default boolean isOk() {
        return this instanceof Ok<T>;
    }

    default boolean isErr() {
        return this instanceof Err<T>;
    }

    default Optional<T> toOptional() {
        return switch (this) {
            case Ok<T>(var value) -> Optional.of(value);
            case Err<T> _ -> Optional.empty();
        };
    }

    default T orElseThrow() {
        return switch (this) {
            case Ok<T>(var value) -> value;
            case Err<T>(var message) -> throw new IllegalArgumentException(message);
        };
    }

    default <U> AlertResult<U> map(Function<? super T, ? extends U> mapper) {
        return switch (this) {
            case Ok<T>(var value) -> ok(mapper.apply(value));
            case Err<T>(var message) -> err(message);
        };
    }

    default <U> AlertResult<U> flatMap(Function<? super T, AlertResult<U>> mapper) {
        return switch (this) {
            case Ok<T>(var value) -> Objects.requireNonNull(mapper.apply(value), "flatMap result");
            case Err<T>(var message) -> err(message);
        };
    }
}

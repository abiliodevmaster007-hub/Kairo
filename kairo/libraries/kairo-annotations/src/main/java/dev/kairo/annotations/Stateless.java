package dev.kairo.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a field as explicitly stateless / non-reactive.
 * Changes to @Stateless fields are never snapshot-diffed and never trigger UI recomputations.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface Stateless {
}

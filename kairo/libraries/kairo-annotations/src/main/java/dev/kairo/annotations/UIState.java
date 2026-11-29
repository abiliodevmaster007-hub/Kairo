package dev.kairo.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a field (primitive or object) as reactive UI state managed automatically by Kairo.
 * Reassignments and mutations inside UI actions or setState(...) trigger incremental updates
 * only for bindings that depend on the changed field.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface UIState {
}

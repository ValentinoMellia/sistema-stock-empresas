package com.stockempresas.shared;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * For a list that has only one order and refuses "sort" (see PageQuery#refuseSort), so that the
 * documentation of the API does not offer it. ApiSpecificationTest fails if one of the two is missing.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface FixedOrder {
}

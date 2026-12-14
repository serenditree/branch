package io.serenditree.fence.annotation;

import io.serenditree.fence.model.FenceRecord;
import io.serenditree.fence.model.enums.FenceActionType;
import io.serenditree.fence.model.enums.RoleType;
import jakarta.enterprise.util.Nonbinding;
import jakarta.interceptor.InterceptorBinding;

import java.lang.annotation.*;
import java.time.temporal.ChronoUnit;

/**
 * Interceptor binding for security interceptor. On a resource class, it applies to every resource method without its
 * own {@link Fenced} or {@link Open}.
 */
@Inherited
@InterceptorBinding
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface Fenced {

    /**
     * Roles which are allowed to access the annotated resource. Resources that allow {@link RoleType#SYSTEM} are for
     * other services: they take system tokens only, all others session tokens only.
     *
     * @return Array of {@link RoleType}.
     */
    @Nonbinding
    RoleType[] rolesAllowed() default {};

    /**
     * Identifiers for additional policies.
     *
     * @return Array of policies.
     */
    @Nonbinding
    String[] policies() default {};

    /**
     * Individual authorization check is required to access the annotated resource.
     *
     * @return Flag to indicate action based authorization.
     */
    @Nonbinding
    boolean actionBased() default false;

    /**
     * Makes the principal the target of the action based authorization, for actions on the user's own data.
     *
     * @return Flag to indicate that the principal is the target.
     */
    @Nonbinding
    boolean targetPrincipal() default false;

    /**
     * Triggers the record interceptor.
     *
     * @return Flag which indicates if a record should be created or deleted.
     */
    boolean createOrDeleteRecord() default false;

    /**
     * Indicates which record is created.
     *
     * @return {@link FenceActionType}
     */
    @Nonbinding
    FenceActionType recordType() default FenceActionType.METHOD;

    /**
     * Flag to indicate whether the existence or absence of an {@link FenceRecord} record is required.
     *
     * @return True or false.
     */
    @Nonbinding
    boolean recordRequired() default true;

    /**
     * Number of records which are allowed or required for authorization.
     *
     * @return Number of records
     */
    @Nonbinding
    int recordCount() default -1;

    /**
     * Expiration time of {@link FenceRecord}.
     *
     * @return Expiration time.
     */
    @Nonbinding
    int expirationTime() default 0;

    /**
     * Unit of {@code expirationTime}.
     *
     * @return {@link ChronoUnit}.
     */
    @Nonbinding
    ChronoUnit expirationUnit() default ChronoUnit.FOREVER;
}

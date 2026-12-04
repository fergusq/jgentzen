package org.kaivos.gentzen;

import java.util.Map;
import java.util.Optional;
import org.kaivos.gentzen.ExpressionType.TypeVar;
import org.kaivos.gentzen.exceptions.TypeUnificationException;
import org.kaivos.gentzen.exceptions.KindCheckException;

public sealed interface Unifiable<T extends HasTypeVars<T>> extends HasTypeVars<T> permits ExpressionType {
    Map<TypeVar, HasTypeVars<?>> unify(
        ExpressionType other,
        Scope scope
    ) throws TypeUnificationException;
    Kind kindCheck(Scope scope) throws KindCheckException;

    default Optional<Map<TypeVar, HasTypeVars<?>>> tryUnify(
        ExpressionType other,
        Scope scope
    ) {
        try {
            return Optional.of(unify(other, scope));
        } catch (TypeUnificationException ex) {
            return Optional.empty();
        }
    }
}

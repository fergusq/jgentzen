package org.kaivos.gentzen;

import static java.util.stream.Collectors.toList;
import static org.kaivos.gentzen.Utils.fromEntries;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.kaivos.gentzen.ExpressionType.TypeVar;

public sealed interface HasTypeVars<T extends HasTypeVars<T>>
    extends Type, Instantiable<T>
    permits
        CompileTimeExpression,
        ExpressionType,
        Unifiable,
        RuleSignature.SequentParameter
{
    T substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions);
    T substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions);
    Set<TypeVar> getTypeVars();

    public static <K, T extends HasTypeVars<? extends T>> Map<
        K,
        T
    > mapSubstitute(
        Map<K, T> map,
        Map<TypeVar, ? extends HasTypeVars<?>> substitutions
    ) {
        return map
            .entrySet()
            .stream()
            .map(e ->
                Map.entry(e.getKey(), e.getValue().substitute(substitutions))
            )
            .collect(fromEntries());
    }

    public static <T extends HasTypeVars<? extends T>> List<T> listSubstitute(
        Collection<T> list,
        Map<TypeVar, ? extends Unifiable<?>> substitutions
    ) {
        return list
            .stream()
            .map(i -> i.substitute(substitutions))
            .collect(toList());
    }

    public static <T extends HasTypeVars<? extends T>> Stream<T> streamSubstitute(
        Collection<T> list,
        Map<TypeVar, ? extends Unifiable<?>> substitutions
    ) {
        return list.stream().map(i -> i.substitute(substitutions));
    }

    public static <K, T extends HasTypeVars<? extends T>> Map<
        K,
        T
    > mapSubstituteTypeParams(
        Map<K, T> map,
        Map<String, ? extends Unifiable<?>> substitutions
    ) {
        return map
            .entrySet()
            .stream()
            .map(e ->
                Map.entry(
                    e.getKey(),
                    e.getValue().substituteTypeParams(substitutions)
                )
            )
            .collect(fromEntries());
    }

    public static <T extends HasTypeVars<? extends T>> List<T> listSubstituteTypeParams(
        Collection<T> list,
        Map<String, ? extends Unifiable<?>> substitutions
    ) {
        return list
            .stream()
            .map(i -> i.substituteTypeParams(substitutions))
            .collect(toList());
    }

    public static <T extends HasTypeVars<? extends T>> Stream<T> streamSubstituteTypeParams(
        Collection<T> list,
        Map<String, ? extends Unifiable<?>> substitutions
    ) {
        return list.stream().map(i -> i.substituteTypeParams(substitutions));
    }
}

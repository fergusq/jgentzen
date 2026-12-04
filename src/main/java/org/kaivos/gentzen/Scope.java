package org.kaivos.gentzen;

import java.util.Map;
import java.util.Optional;

public class Scope {
    private Optional<Scope> parent;
    private Map<String, RuleSignature> definedRules;
    private Map<String, DefinedType> definedTypes;
    private Map<String, RuleSignature.SequentParameter> boundVariables;

    public Scope(
        Map<String, RuleSignature> definedRules,
        Map<String, DefinedType> definedTypes,
        Map<String, RuleSignature.SequentParameter> boundVariables
    ) {
        this.parent = Optional.empty();
        this.definedRules = definedRules;
        this.definedTypes = definedTypes;
        this.boundVariables = boundVariables;
    }

    public Scope(
        Scope parent,
        Map<String, RuleSignature> definedRules,
        Map<String, DefinedType> definedTypes,
        Map<String, RuleSignature.SequentParameter> boundVariables
    ) {
        this.parent = Optional.of(parent);
        this.definedRules = definedRules;
        this.definedTypes = definedTypes;
        this.boundVariables = boundVariables;
    }

    public Optional<RuleSignature> resolveRule(String name) {
        if (definedTypes.containsKey(name) && definedTypes.get(name).ruleKind().isPresent()) {
            return Optional.of(definedTypes.get(name).ruleKind().get().withInstance(nextCounter()));
        }
        if (definedRules.containsKey(name)) {
            return Optional.of(definedRules.get(name).withInstance(nextCounter()));
        } else {
            return parent.flatMap(p -> p.resolveRule(name));
        }
    }

    public Optional<RuleSignature.SequentParameter> resolveVariable(String name) {
        if (boundVariables.containsKey(name)) {
            return Optional.of(boundVariables.get(name).withInstance(nextCounter()));
        } else {
            return parent.flatMap(p -> p.resolveVariable(name));
        }
    }

    public Optional<DefinedType> resolveType(String name) {
        if (definedTypes.containsKey(name)) {
            return Optional.of(definedTypes.get(name));
        } else {
            return parent.flatMap(p -> p.resolveType(name));
        }
    }

    public Map<String, RuleSignature> getDefinedRules() {
        return definedRules;
    }

    public Map<String, DefinedType> getDefinedTypes() {
        return definedTypes;
    }

    public Map<String, RuleSignature.SequentParameter> getBoundVariables() {
        return boundVariables;
    }

    @Override
    public String toString() {
        return "Scope[parent=" + parent + ", definedRules=" + definedRules + ", definedTypes" + definedTypes + ", boundVariables=" + boundVariables + "]";
    }

    private static long COUNTER = 0;

    public static long nextCounter() {
        if (COUNTER < 0) {
            throw new RuntimeException("Counter overflow");
        }
        return COUNTER++;
    }
}

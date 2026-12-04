package org.kaivos.gentzen;

import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;
import static org.kaivos.gentzen.Utils.fromEntries;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.antlr.v4.runtime.Token;
import org.kaivos.gentzen.ExpressionType.TypeVar;
import org.kaivos.gentzen.exceptions.TypeUnificationException;
import org.kaivos.gentzen.exceptions.KindCheckException;
import org.kaivos.gentzen.exceptions.NotImplementedException;
import org.kaivos.gentzen.exceptions.TypeCheckException;

public record RuleSignature(java.util.List<Sequent> above, Sequent below) implements Type {
    @Override
    public String toGentzen() {
        return "(" + above.stream().map(Sequent::toGentzen).collect(joining("; ")) + ") / (" + below.toGentzen() + ")";
    }
    public RuleSignature withInstance(long instance) {
        return new RuleSignature(
            above.stream().map(s -> s.withInstance(instance)).toList(),
            below.withInstance(instance)
        );
    }
    public RuleSignature expandVariadicForArgumentCount(long numberOfArgsIncludingPremises, long numArgsThatAreVariadicParams, String ruleName, Token start, Token stop) throws TypeCheckException {
        var ruleNumberedParams = below.numberedParams();
        // Perform variadic arguments expansion if necessary
        // This will change numbered params, e.g.
        // if args are a b c and params are $1(?a), $2(*b) -> params will become $1(?a), $2(?b/1), $3(?b/2)
        var numVariadic = ruleNumberedParams.values().stream().filter(p -> p.type().isVariadic()).count();
        var numNonVariadic = ruleNumberedParams.size() - numVariadic;
        var numPremises = above.size();
        if (numVariadic == 0) {
            var numParams = ruleNumberedParams.size();
            if (numberOfArgsIncludingPremises != numParams + numPremises) {
                throw new TypeCheckException(
                    "wrong number of arguments for \"" + ruleName
                    + "\": expected " + (numParams + numPremises) + " ("
                    + numParams + " parameters and "
                    + numPremises + " above sequents),"
                    + " but got total of " + numberOfArgsIncludingPremises,
                    start, stop
                );
            }
            return this;
        } else {
            var numVarArgs = numberOfArgsIncludingPremises - numPremises - numNonVariadic;
            if (numVarArgs < 0) {
                throw new TypeCheckException(
                    "wrong number of arguments for \"" + ruleName
                    + "\": expected at least " + (numNonVariadic + numPremises) + " ("
                    + "at least " + numNonVariadic + " parameters and exactly "
                    + numPremises + " above sequents),"
                    + " but got total of " + numberOfArgsIncludingPremises,
                    start, stop
                );
            } else if (numVarArgs % numVariadic != 0) {
                throw new TypeCheckException(
                    "wrong number of arguments for \"" + ruleName
                    + "\": the rule has " + numVariadic + " variadic parameters,"
                    + " so the number of arguments corresponding to the variadic parameters"
                    + " must be divisible by " + numVariadic
                    + ", but received " + numVarArgs + " arguments excluding non-variadic parameters",
                    start, stop
                );
            } else {
                if (numArgsThatAreVariadicParams == numVariadic && numVarArgs == numVariadic) {
                    // all args are themselves variadic parameters AND there is one argument per parameter
                    // no expansion needed, proceed normally
                    return this;
                } else if (numArgsThatAreVariadicParams == 0) {
                    // no variadic variables as arguments, do expansion
                    return new RuleSignature(
                        above.stream().map(s -> s.expandVariadic(numVarArgs / numVariadic)).toList(),
                        below.expandVariadic(numVarArgs / numVariadic)
                    );
                }
                else {
                    throw new TypeCheckException(
                        "cannot mix variadic and non-variadic variables in the arguments to \""
                        + ruleName + "\": expected exactly " + numVariadic + " variadic variables, got " + numArgsThatAreVariadicParams,
                        start, stop
                    );
                }
            }
        }
    }
    public RuleSignature negateParameterBelow(int parameter) {
        return new RuleSignature(above, below.negateParameter(parameter));
    }
    public RuleSignature swapForFreeVariable(int parameter, String variable) {
        return new RuleSignature(above, below.swapForFreeVariable(parameter, variable));
    }
    public RuleSignature substituteSequentUnificationResult(SequentUnificationResult substitutions, Scope scope) throws TypeUnificationException {
        return substituteSequentUnificationResult(substitutions, scope, false);
    }
    public RuleSignature substituteSequentUnificationResult(SequentUnificationResult substitutions, Scope scope, boolean noContextVars) throws TypeUnificationException {
        ArrayList<Sequent> newAbove = new ArrayList<>();
        for (var a : above) {
            newAbove.add(a.substituteSequentUnificationResult(substitutions, scope, noContextVars));
        }
        return new RuleSignature(
            newAbove,
            below.substituteSequentUnificationResult(substitutions, scope, noContextVars)
        );
    }
    public RuleSignature substitute(Map<ExpressionType.TypeVar, ? extends HasTypeVars<?>> substitutions) throws TypeUnificationException {
        ArrayList<Sequent> newAbove = new ArrayList<>();
        for (var a : above) {
            newAbove.add(a.substitute(substitutions));
        }
        return new RuleSignature(
            newAbove,
            below.substitute(substitutions)
        );
    }
    public RuleSignature substituteTypeParams(Map<String, ? extends ExpressionType> substitutions) throws TypeUnificationException {
        ArrayList<Sequent> newAbove = new ArrayList<>();
        for (var a : above) {
            newAbove.add(a.substituteTypeParams(substitutions));
        }
        return new RuleSignature(
            newAbove,
            below.substituteTypeParams(substitutions)
        );
    }
    public SequentUnificationResult unify(RuleSignature other, Scope scope) throws TypeUnificationException {
        if (above.size() != other.above().size()) {
            throw new TypeUnificationException("rules have different number of above sequents", this, other);
        }
        var result = SequentUnificationResult.empty();
        for (int i = 0; i < above.size(); i++) {
            result = result.mergeWith(above.get(i).unify(other.above().get(i), scope), scope);
        }
        result = below.substituteSequentUnificationResult(result, scope, false)
            .unify(other.below().substituteSequentUnificationResult(result, scope, false), scope);
        return result;
    }

    public void kindCheck(Scope scope) throws KindCheckException {
        for (var sequent : above) {
            sequent.kindCheck(scope);
        }
        below.kindCheck(scope);
    }

    public static record ContextVarParameter(ContextVar var, Boolean input) implements Instantiable<ContextVarParameter> {
        @Override
		public ContextVarParameter withInstance(long instance) {
			return new ContextVarParameter(var.withInstance(instance), input);
		}
    }

    public static record ContextVar(String name, long instance) implements Instantiable<ContextVar> {
        public String toGentzen() {
            return "*" + name + (instance != 0 ? "." + instance : "");
        }

        @Override
        public ContextVar withInstance(long newInstance) {
            if (instance == 0) {
                return new ContextVar(name, newInstance);
            } else {
                return this;
            }
        }
    }

    public static record SequentParameter(ExpressionType type, Boolean input) implements HasTypeVars<SequentParameter> {
		@Override
		public SequentParameter withInstance(long instance) {
			return new SequentParameter(type.withInstance(instance), input);
		}

		@Override
		public SequentParameter substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
			return new SequentParameter(type.substitute(substitutions), input);
		}

		@Override
		public SequentParameter substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
            return new SequentParameter(type.substituteTypeParams(substitutions), input);
		}

		public void kindCheck(Scope scope, String identifier) throws KindCheckException {
		    type.kindCheck(scope).orElse(Kind.CONCRETE).expectConcrete("sequent parameter " + identifier);
		}

		@Override
		public String toGentzen() {
			throw new NotImplementedException();
		}

		@Override
		public Set<TypeVar> getTypeVars() {
			return type.getTypeVars();
		}
    }
    public static record Sequent(
        Map<Integer, SequentParameter> numberedParams,
        Map<String, SequentParameter> freeVariables,
        java.util.List<ContextVarParameter> contextVars
    ) implements Type {
        public String toGentzen() {
            return List.of(true, false).stream().map(input -> {
                ArrayList<String> strings = new ArrayList<>();
                numberedParams.forEach((k, v) -> { if (v.input() == input) strings.add("$" + k + "(" + v.type().toGentzen() + ")"); });
                freeVariables.forEach((k, v) -> { if (v.input() == input) strings.add(k + ":" + v.type().toGentzen()); });
                contextVars.forEach(v -> { if (v.input() == input) strings.add(v.var().toGentzen()); });
                return strings.stream().collect(joining(", "));
            }).collect(joining(" |- ")).strip();
        }
        public Sequent withInstance(long instance) {
            return new Sequent(
                Instantiable.mapWithInstance(numberedParams, instance),
                Instantiable.mapWithInstance(freeVariables, instance),
                Instantiable.listWithInstance(contextVars, instance)
            );
        }
        /**
        * Perform variadic arguments expansion if necessary
        * This will change numbered params, e.g.
        * if args are a b c and params are $1(?a), $2(*b) -> params will become $1(?a), $2(?b/1), $3(?b/2)
        * @param numExpanded how many parameters to replace the variadic params with
        * @return the expanded sequent
        */
        public Sequent expandVariadic(long numExpanded) {
            var newNumberedParams = new HashMap<Integer, SequentParameter>();
            var j = 1;
            for (var i = 0; i < numberedParams.size(); i++) {
                if (numberedParams.get(i+1).type().isVariadic()) {
                    for (var k = 0; k < numExpanded; k++) {
                        // subtitute variadic type vars (such as *a)
                        // with normal type vars (such as ?a/1)
                        // where the number is the number of this argument,
                        // so that each one gets its own type var
                        var suffix = "/" + j;
                        var typeVarSubstitutions = numberedParams.get(i+1)
                            .type()
                            .getTypeVars()
                            .stream()
                            .filter(tv -> tv.variadic())
                            .collect(toMap(
                                tv -> tv,
                                tv -> new ExpressionType.TypeVar(tv.name() + suffix, false, tv.instance())
                            ));
                        newNumberedParams.put(j++, numberedParams.get(i+1).substitute(typeVarSubstitutions));
                    }
                } else {
                    newNumberedParams.put(j++, numberedParams.get(i+1));
                }
            }
            return new Sequent(
                newNumberedParams,
                freeVariables,
                contextVars
            );
        }
        public Sequent negateParameter(int parameter) {
            var newNumberedParams = new HashMap<>(numberedParams);
            if (numberedParams.containsKey(parameter)) {
                newNumberedParams.put(parameter, new SequentParameter(
                    new ExpressionType.Not(numberedParams.get(parameter).type()),
                    !numberedParams.get(parameter).input()
                ));
            }
            return new Sequent(newNumberedParams, freeVariables, contextVars);
        }
        public Sequent swapForFreeVariable(int parameter, String variable) {
            var newNumberedParams = new HashMap<>(numberedParams);
            var newFreeVariables = new HashMap<>(freeVariables);
            if (numberedParams.containsKey(parameter)) {
                newNumberedParams.remove(parameter);
                newFreeVariables.put(variable, numberedParams.get(parameter));
            }
            return new Sequent(newNumberedParams, newFreeVariables, contextVars);
        }
        public Sequent substituteSequentUnificationResult(SequentUnificationResult substitutions, Scope scope, boolean noContextVars) throws TypeUnificationException {
            HashMap<String, SequentParameter> newFreeVariables = new HashMap<>(freeVariables);
            List<ContextVarParameter> newContextVars = new ArrayList<>();
            if (noContextVars) {
                newContextVars = contextVars;
            } else {
                for (ContextVarParameter cvarp : contextVars) {
                    if (substitutions.contextUnification().containsKey(cvarp)) {
                        for (Map.Entry<String, SequentParameter> entry : substitutions.contextUnification().get(cvarp).entrySet()) {
                            String variable = entry.getKey();
                            SequentParameter newValue = entry.getValue();
                            if (newFreeVariables.containsKey(variable)) {
                                newValue = newValue.substitute(newValue.type().unify(newFreeVariables.get(variable).type(), scope));
                                /*throw new RuntimeException(
                                    "illegal substitution of existing parameter " + variable
                                    + ": tried to subtitute " + variable + " -> " + newValue
                                    + ", but " + freeVariables + " already has " + variable
                                    + "; substitutions: " + substitutions);*/
                            }
                            newFreeVariables.put(variable, newValue);
                        }
                    } else {
                        newContextVars.add(cvarp);
                    }
                }
            }
            return new Sequent(
                HasTypeVars.mapSubstitute(numberedParams, substitutions.typeUnification()),
                newFreeVariables,
                newContextVars
            );
        }
        public Sequent substitute(Map<ExpressionType.TypeVar, ? extends HasTypeVars<?>> substitutions) {
            return new Sequent(
                HasTypeVars.mapSubstitute(numberedParams, substitutions),
                HasTypeVars.mapSubstitute(freeVariables, substitutions),
                contextVars
            );
        }
        public Sequent substituteTypeParams(Map<String, ? extends ExpressionType> substitutions) {
            return new Sequent(
                HasTypeVars.mapSubstituteTypeParams(numberedParams, substitutions),
                HasTypeVars.mapSubstituteTypeParams(freeVariables, substitutions),
                contextVars
            );
        }
        public SequentUnificationResult unify(Sequent other, Scope scope) throws TypeUnificationException {
            var ans = new SequentUnificationResult(Map.of(), Map.of());
            for (var input : List.of(true, false)) {
                var thisNumberedParams = numberedParams
                    .entrySet().stream()
                    .filter(e -> e.getValue().input() == input)
                    .collect(fromEntries());
                var otherNumberedParams = other.numberedParams()
                    .entrySet().stream()
                    .filter(e -> e.getValue().input() == input)
                    .collect(fromEntries());
                var thisFreeVariables = freeVariables
                    .entrySet().stream()
                    .filter(e -> e.getValue().input() == input)
                    .collect(fromEntries());
                var otherFreeVariables = other.freeVariables()
                    .entrySet().stream()
                    .filter(e -> e.getValue().input() == input)
                    .collect(fromEntries());
                var thisContextVars = contextVars.stream().filter(c -> c.input() == input).toList();
                var otherContextVars = other.contextVars().stream().filter(c -> c.input() == input).toList();

                if (!thisNumberedParams.keySet().containsAll(otherNumberedParams.keySet())
                    || !otherNumberedParams.keySet().containsAll(thisNumberedParams.keySet())) {
                    throw new TypeUnificationException("numbered parameters mismatch", this, other);
                }
                if (thisContextVars.size() > 1 || otherContextVars.size() > 1) {
                    throw new TypeUnificationException("cannot unify multiple contexts", this, other);
                }
                if (!thisFreeVariables.keySet().containsAll(otherFreeVariables.keySet()) && thisContextVars.size() == 0
                    || !otherFreeVariables.keySet().containsAll(thisFreeVariables.keySet()) && otherContextVars.size() == 0) {
                    throw new TypeUnificationException("non-numbered parameters mismatch", this, other);
                }
                Map<TypeVar, HasTypeVars<?>> result = Map.of();
                for (int i : thisNumberedParams.keySet()) {
                    result = ExpressionType.mergeUnification(result, thisNumberedParams.get(i).type().unify(otherNumberedParams.get(i).type(), scope), scope);
                }
                Set<String> intersection = thisFreeVariables.keySet().stream().filter(otherFreeVariables::containsKey).collect(toSet());
                Map<String, SequentParameter> leftDifference = new HashMap<>(thisFreeVariables);
                otherFreeVariables.keySet().forEach(leftDifference::remove);
                Map<String, SequentParameter> rightDifference = new HashMap<>(otherFreeVariables);
                thisFreeVariables.keySet().forEach(rightDifference::remove);
                Map<String, SequentParameter> xor = new HashMap<>();
                /*System.err.println("this: " + this.toGentzen());
                System.err.println("other: " + other.toGentzen());
                System.err.println("thisContextVars: " + thisContextVars);
                System.err.println("otherContextVars: " + otherContextVars);
                System.err.println("thisFreeVariables: " + thisFreeVariables);
                System.err.println("otherFreeVariables: " + otherFreeVariables);
                System.err.println("intersection: " + intersection);
                System.err.println("leftDifference: " + leftDifference);
                System.err.println("rightDifference: " + rightDifference);*/
                if (thisContextVars.size() > 0 && thisContextVars.equals(otherContextVars)) {
                    xor.putAll(leftDifference);
                    for (var entry : rightDifference.entrySet()) {
                        if (xor.containsKey(entry.getKey())) {
                            throw new RuntimeException("context var unification not implemented");
                        }
                        xor.put(entry.getKey(), entry.getValue());
                    }
                    for (var key : xor.keySet()) {
                        if (thisFreeVariables.containsKey(key) || otherFreeVariables.containsKey(key)) {
                            throw new TypeUnificationException("cannot unify context variables", this, other);
                        }
                    }
                }
                //System.err.println("xor: " + xor);
                for (String key : intersection) {
                    result = ExpressionType.mergeUnification(result, thisFreeVariables.get(key).type().unify(otherFreeVariables.get(key).type(), scope), scope);
                }
                ans = ans.mergeWith(new SequentUnificationResult(
                    result,
                    otherContextVars.size() > 0 && thisContextVars.size() > 0 ? (
                        thisContextVars.get(0).equals(otherContextVars.get(0))
                        ? Map.of(thisContextVars.get(0), xor)
                        : Map.of(thisContextVars.get(0), rightDifference, otherContextVars.get(0), leftDifference)
                    ) :
                    otherContextVars.size() > 0 ? Map.of(otherContextVars.get(0), leftDifference) :
                    thisContextVars.size() > 0 ? Map.of(thisContextVars.get(0), rightDifference) :
                    Map.of()
                    /*
                    leftDifference.size() > 0 && rightDifference.size() > 0 ? Map.of(contextVars.get(0), rightDifference, other.contextVars().get(0), leftDifference) :
                    leftDifference.size() > 0 ? Map.of(other.contextVars().get(0), leftDifference) :
                    rightDifference.size() > 0 ? Map.of(contextVars.get(0), rightDifference) :
                    Map.of()*/
                ), scope);
            }
            return ans;
        }
        public void kindCheck(Scope scope) throws KindCheckException {
            for (var i = 0; i < numberedParams.size(); i++) {
                if (!numberedParams.containsKey(i+1)) {
                    throw new KindCheckException("the sequent " + toGentzen() + " is missing the numbered parameter $" + i);
                }
            }
            for (var param : numberedParams.entrySet()) {
                param.getValue().kindCheck(scope, "$" + param.getKey() + " of the sequent " + toGentzen());
            }
            for (var param : freeVariables.entrySet()) {
                param.getValue().kindCheck(scope, param.getKey() + " of the sequent " + toGentzen());
            }
        }
    }

    public static record SequentUnificationResult(
        Map<TypeVar, HasTypeVars<?>> typeUnification,
        Map<ContextVarParameter, Map<String, SequentParameter>> contextUnification
    ) {
        public static SequentUnificationResult empty() {
            return new SequentUnificationResult(Map.of(), Map.of());
        }
        SequentUnificationResult mergeWith(SequentUnificationResult other, Scope scope) throws TypeUnificationException {
            var typeUnification = ExpressionType.mergeUnification(this.typeUnification(), other.typeUnification(), scope);
            var contextUnification = new HashMap<>(this.contextUnification());
            for (var entry : other.contextUnification().entrySet()) {
                var cvar = entry.getKey();
                var unification = entry.getValue();
                if (contextUnification.containsKey(cvar)) {
                    var result = new HashMap<>(contextUnification.get(cvar));
                    for (var entry2 : unification.entrySet()) {
                        if (!result.containsKey(entry2.getKey())) {
                            result.put(entry2.getKey(), entry2.getValue());
                        } else {
                            var subs = entry2.getValue().type().unify(result.get(entry2.getKey()).type(), scope);
                            result.put(entry2.getKey(), entry2.getValue().substitute(subs));
                            typeUnification = ExpressionType.mergeUnification(typeUnification, subs, scope);
                        }
                    }
                    contextUnification.put(cvar, result);
                } else {
                    contextUnification.put(cvar, unification);
                }
            }
            return new SequentUnificationResult(typeUnification, contextUnification);
        }
    }
}

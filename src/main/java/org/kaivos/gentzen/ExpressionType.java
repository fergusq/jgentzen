package org.kaivos.gentzen;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.kaivos.gentzen.exceptions.TypeUnificationException;
import org.kaivos.gentzen.Kind.RuleKind;
import org.kaivos.gentzen.exceptions.KindCheckException;
import org.kaivos.gentzen.exceptions.TypeCheckException;

import static org.kaivos.gentzen.Utils.fromEntries;

public sealed interface ExpressionType extends Unifiable<ExpressionType>, HasTypeVars<ExpressionType> {

    default String toParensGentzen() {
        return toGentzen();
    }

    java.util.List<ExpressionType> getChildren();

    Optional<Kind> kindCheck(Scope scope) throws KindCheckException;

    @Override
    default Set<TypeVar> getTypeVars() {
        var result = new HashSet<TypeVar>();
        getChildren().stream().map(ExpressionType::getTypeVars).forEach(result::addAll);
        return result;
    }

    /**
     * For each custom type in this type, returns if it's negated an odd amount (false) or an even amount (true) of times.
     * This is used to determine if type aliases such as t := ~ t break positivity.
     */
    default Map<PossibleCustomType, Boolean> getCustomTypesAndPositivity() {
        var result = new HashMap<PossibleCustomType, Boolean>();
        getChildren().stream()
            .map(ExpressionType::getCustomTypesAndPositivity)
            .forEach(childResult -> childResult.forEach((k, v) -> result.merge(k, v, (a, b) -> a && b)));
        return result;
    }

    default boolean isVariadic() {
        return getChildren().stream().map(ExpressionType::isVariadic).reduce(false, (a, b) -> a || b);
    }

    default ExpressionType withInstance(long instance) {
        Map<TypeVar, ExpressionType> typeVars = getTypeVars()
            .stream()
            .map(v -> Map.entry(v, v.withInstance(instance)))
            .collect(fromEntries());
        return substitute(typeVars);
    }

    static Map<TypeVar, HasTypeVars<?>> mergeUnification(Map<TypeVar, HasTypeVars<?>> bindings, Map<TypeVar, HasTypeVars<?>> otherBindings, Scope scope) throws TypeUnificationException {
        var result = new HashMap<>(bindings);
        ArrayDeque<Map.Entry<TypeVar, HasTypeVars<?>>> stack = new ArrayDeque<>();
        stack.addAll(otherBindings.entrySet());
        while (!stack.isEmpty()) {
            var entry = stack.removeLast();
            TypeVar newTv = entry.getKey();
            var newType = entry.getValue().substitute(result);
            if (newType.equals(newTv)) {
                continue;
            } else if (newType.getTypeVars().contains(newTv)) {
                throw new TypeUnificationException(newTv, newType);
            }
            if (result.containsKey(newTv)) {
                if (newType instanceof Unifiable<?> u && result.get(newTv) instanceof ExpressionType et) {
                    var unification = u.unify(et, scope);
                    stack.addAll(unification.entrySet());
                } else {
                    throw new TypeUnificationException(newType, result.get(newTv));
                }
            }
            var tmp = Map.of(newTv, newType);
            result.replaceAll((_, v) -> v.substitute(tmp));
            result.put(newTv, newType);
        }
        return result;
    }

    public record TypeVar(String name, boolean variadic, long instance) implements ExpressionType {
        public TypeVar withInstance(long newInstance) {
            if (instance == 0) {
                return new TypeVar(name, variadic, newInstance);
            } else {
                return this;
            }
        }
        @Override
        public String toGentzen() {
            if (variadic) {
                return "*" + name + (instance != 0 ? "."+instance : "");
            } else {
                return "?" + name + (instance != 0 ? "."+instance : "");
            }
        }
        @Override
        public java.util.List<ExpressionType> getChildren() {
	        return java.util.List.of();
        }
        @Override
        public Set<TypeVar> getTypeVars() {
            return Set.of(this);
        }
        @Override
        public boolean isVariadic() {
            return variadic;
        }
        @Override
        public ExpressionType substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
            if (substitutions.containsKey(this)) {
                var result = substitutions.get(this);
                switch (result) {
                    case ExpressionType et -> {
                        return et;
                    }
                    case CompileTimeExpression<?> e -> {
                        return new RuleBodyType(e);
                    }
                    default -> {
                        throw new RuntimeException("cannot substitute " + this.toGentzen() + " with " + result.toGentzen());
                    }
                }
            } else {
                return this;
            }
        }
        @Override
        public ExpressionType substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
            return this;
        }
        @Override
        public Map<TypeVar, HasTypeVars<?>> unify(ExpressionType other, Scope scope) throws TypeUnificationException {
            if (other.equals(this)) {
                return Map.of();
            } else if (other.getTypeVars().contains(this)) {
                // recursive case not handled
                // this might cause problems with high-order types
                // certainly something like ?t == ident ?t should unify, if ident t := t
                throw new TypeUnificationException(this, other);
            } else if (instance == 0) {
                // instance 0 means that
                // this this is a type variable of the same rule we are currently type checking
                // it cannot be bound, but we can bind other if it's not an instance 0 typevar
                if (other instanceof TypeVar tv && tv.instance != 0 && tv.variadic == this.variadic) {
                    return Map.of(tv, this);
                }
                throw new TypeUnificationException(this, other);
            } else if (variadic) {
                // we are a variadic type variable (e.g. we are *a inside $1(*a))
                // we can ONLY unify with other variadic type variables
                if (other instanceof TypeVar tv && tv.variadic) {
                    return Map.of(this, other);
                }
                throw new TypeUnificationException(this, other);
            }

            // instance != 0, so we can unify
            return Map.of(this, other);
        }
        @Override
        public Optional<Kind> kindCheck(Scope scope) throws KindCheckException {
            return Optional.empty();
        }
    }

    public record Not(ExpressionType type) implements ExpressionType {
        @Override
        public String toGentzen() {
            return switch (type) {
                case Box b -> switch (b.type()) {
                    case Not n -> "<> " + n.toParensGentzen();
                    default -> "~ " + type.toParensGentzen();
                };
                default -> "~ " + type.toParensGentzen();
            };
        }
        @Override
        public String toParensGentzen() {
            return "(" + toGentzen() + ")";
        }
        @Override
        public java.util.List<ExpressionType> getChildren() {
	        return java.util.List.of(type);
        }
        @Override
        public Map<PossibleCustomType, Boolean> getCustomTypesAndPositivity() {
            var result = new HashMap<>(type.getCustomTypesAndPositivity());
            result.replaceAll((_, v) -> !v);
            return result;
        }
        @Override
        public ExpressionType substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
            return new Not(type.substitute(substitutions));
        }
        @Override
        public ExpressionType substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
            return new Not(type.substituteTypeParams(substitutions));
        }
        @Override
        public Map<TypeVar, HasTypeVars<?>> unify(ExpressionType other, Scope scope) throws TypeUnificationException {
            if (other instanceof TypeVar tv) {
                return tv.unify(this, scope);
            } else if (other instanceof CustomType || other instanceof Apply) {
                return other.unify(this, scope);
            } else if (other instanceof Not t) {
                return type.unify(t.type, scope);
            } else {
                throw new TypeUnificationException(this, other);
            }
        }
        @Override
        public Optional<Kind> kindCheck(Scope scope) throws KindCheckException {
            type.kindCheck(scope).orElse(Kind.CONCRETE).expectConcrete("type argument for ~");
            return Optional.of(Kind.CONCRETE);
        }
    }

    public record And(ExpressionType left, ExpressionType right) implements ExpressionType {
        @Override
        public String toGentzen() {
            return left.toParensGentzen() + " /\\ " + right.toParensGentzen();
        }
        @Override
        public String toParensGentzen() {
            return "(" + toGentzen() + ")";
        }
        @Override
        public java.util.List<ExpressionType> getChildren() {
	        return java.util.List.of(left, right);
        }
        @Override
        public ExpressionType substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
            return new And(left.substitute(substitutions), right.substitute(substitutions));
        }
        @Override
        public ExpressionType substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
            return new And(left.substituteTypeParams(substitutions), right.substituteTypeParams(substitutions));
        }
        @Override
        public Map<TypeVar, HasTypeVars<?>> unify(ExpressionType other, Scope scope) throws TypeUnificationException {
            if (other instanceof TypeVar tv) {
                return tv.unify(this, scope);
            } else if (other instanceof CustomType || other instanceof Apply) {
                return other.unify(this, scope);
            } else if (other instanceof And t) {
                return mergeUnification(left.unify(t.left, scope), right.unify(t.right, scope), scope);
            } else {
                throw new TypeUnificationException(this, other);
            }
        }
        @Override
        public Optional<Kind> kindCheck(Scope scope) throws KindCheckException {
            left.kindCheck(scope).orElse(Kind.CONCRETE).expectConcrete("left type argument for /\\");
            right.kindCheck(scope).orElse(Kind.CONCRETE).expectConcrete("right type argument for /\\");
            return Optional.of(Kind.CONCRETE);
        }
    }

    public record Or(ExpressionType left, ExpressionType right) implements ExpressionType {
        @Override
        public String toGentzen() {
            return left.toParensGentzen() + " \\/ " + right.toParensGentzen();
        }
        @Override
        public String toParensGentzen() {
            return "(" + toGentzen() + ")";
        }
        @Override
        public java.util.List<ExpressionType> getChildren() {
	        return java.util.List.of(left, right);
        }
        @Override
        public ExpressionType substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
            return new Or(left.substitute(substitutions), right.substitute(substitutions));
        }
        @Override
        public ExpressionType substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
            return new Or(left.substituteTypeParams(substitutions), right.substituteTypeParams(substitutions));
        }
        @Override
        public Map<TypeVar, HasTypeVars<?>> unify(ExpressionType other, Scope scope) throws TypeUnificationException {
            if (other instanceof TypeVar tv) {
                return tv.unify(this, scope);
            } else if (other instanceof CustomType || other instanceof Apply) {
                return other.unify(this, scope);
            } else if (other instanceof Or t) {
                return mergeUnification(left.unify(t.left, scope), right.unify(t.right, scope), scope);
            } else {
                throw new TypeUnificationException(this, other);
            }
        }
        @Override
        public Optional<Kind> kindCheck(Scope scope) throws KindCheckException {
            left.kindCheck(scope).orElse(Kind.CONCRETE).expectConcrete("left type argument for \\/");
            right.kindCheck(scope).orElse(Kind.CONCRETE).expectConcrete("right type argument for \\/");
            return Optional.of(Kind.CONCRETE);
        }
    }

    public record Maybe(ExpressionType type) implements ExpressionType {
        @Override
        public String toGentzen() {
            return "@ " + type.toParensGentzen();
        }
        @Override
        public String toParensGentzen() {
            return "(" + toGentzen() + ")";
        }
        @Override
        public java.util.List<ExpressionType> getChildren() {
	        return java.util.List.of(type);
        }
        @Override
        public ExpressionType substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
            return new Maybe(type.substitute(substitutions));
        }
        @Override
        public ExpressionType substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
            return new Maybe(type.substituteTypeParams(substitutions));
        }
        @Override
        public Map<TypeVar, HasTypeVars<?>> unify(ExpressionType other, Scope scope) throws TypeUnificationException {
            if (other instanceof TypeVar tv) {
                return tv.unify(this, scope);
            } else if (other instanceof CustomType || other instanceof Apply) {
                return other.unify(this, scope);
            } else if (other instanceof Maybe t) {
                return type.unify(t.type, scope);
            } else {
                throw new TypeUnificationException(this, other);
            }
        }
        @Override
        public Optional<Kind> kindCheck(Scope scope) throws KindCheckException {
            type.kindCheck(scope).orElse(Kind.CONCRETE).expectConcrete("type argument for @");
            return Optional.of(Kind.CONCRETE);
        }
    }

    public record Nat() implements ExpressionType {
        @Override
        public String toGentzen() {
            return "|\\|";
        }
        @Override
        public java.util.List<ExpressionType> getChildren() {
	        return java.util.List.of();
        }
        @Override
        public ExpressionType substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
            return this;
        }
        @Override
        public ExpressionType substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
            return this;
        }
        @Override
        public Map<TypeVar, HasTypeVars<?>> unify(ExpressionType other, Scope scope) throws TypeUnificationException {
            if (other instanceof TypeVar tv) {
                return tv.unify(this, scope);
            } else if (other instanceof CustomType || other instanceof Apply) {
                return other.unify(this, scope);
            } else if (other instanceof Nat) {
                return Map.of();
            } else {
                throw new TypeUnificationException(this, other);
            }
        }
        @Override
        public Optional<Kind> kindCheck(Scope scope) throws KindCheckException {
            return Optional.of(Kind.CONCRETE);
        }
    }

    public record Unit() implements ExpressionType {
        @Override
        public String toGentzen() {
            return "++";
        }
        @Override
        public java.util.List<ExpressionType> getChildren() {
	        return java.util.List.of();
        }
        @Override
        public ExpressionType substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
            return this;
        }
        @Override
        public ExpressionType substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
            return this;
        }
        @Override
        public Map<TypeVar, HasTypeVars<?>> unify(ExpressionType other, Scope scope) throws TypeUnificationException {
            if (other instanceof TypeVar tv) {
                return tv.unify(this, scope);
            } else if (other instanceof CustomType || other instanceof Apply) {
                return other.unify(this, scope);
            } else if (other instanceof Unit) {
                return Map.of();
            } else {
                throw new TypeUnificationException(this, other);
            }
        }
        @Override
        public Optional<Kind> kindCheck(Scope scope) throws KindCheckException {
            return Optional.of(Kind.CONCRETE);
        }
    }

    public record Bottom() implements ExpressionType {
        @Override
        public String toGentzen() {
            return "_|_";
        }
        @Override
        public java.util.List<ExpressionType> getChildren() {
	        return java.util.List.of();
        }
        @Override
        public ExpressionType substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
            return this;
        }
        @Override
        public ExpressionType substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
            return this;
        }
        @Override
        public Map<TypeVar, HasTypeVars<?>> unify(ExpressionType other, Scope scope) throws TypeUnificationException {
            if (other instanceof TypeVar tv) {
                return tv.unify(this, scope);
            } else if (other instanceof CustomType || other instanceof Apply) {
                return other.unify(this, scope);
            } else if (other instanceof Bottom) {
                return Map.of();
            } else {
                throw new TypeUnificationException(this, other);
            }
        }
        @Override
        public Optional<Kind> kindCheck(Scope scope) throws KindCheckException {
            return Optional.of(Kind.CONCRETE);
        }
    }

    public record List(ExpressionType type) implements ExpressionType {
        @Override
        public String toGentzen() {
            return ".. " + type.toParensGentzen();
        }
        @Override
        public String toParensGentzen() {
            return "(" + toGentzen() + ")";
        }
        @Override
        public java.util.List<ExpressionType> getChildren() {
	        return java.util.List.of(type);
        }
        @Override
        public ExpressionType substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
            return new List(type.substitute(substitutions));
        }
        @Override
        public ExpressionType substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
            return new List(type.substituteTypeParams(substitutions));
        }
        @Override
        public Map<TypeVar, HasTypeVars<?>> unify(ExpressionType other, Scope scope) throws TypeUnificationException {
            if (other instanceof TypeVar tv) {
                return tv.unify(this, scope);
            } else if (other instanceof CustomType || other instanceof Apply) {
                return other.unify(this, scope);
            } else if (other instanceof List t) {
                return type.unify(t.type, scope);
            } else {
                throw new TypeUnificationException(this, other);
            }
        }
        @Override
        public Optional<Kind> kindCheck(Scope scope) throws KindCheckException {
            type.kindCheck(scope).orElse(Kind.CONCRETE).expectConcrete("type argument for ..");
            return Optional.of(Kind.CONCRETE);
        }
    }

    public record Box(ExpressionType type) implements ExpressionType {
        @Override
        public String toGentzen() {
            return "[] " + type.toParensGentzen();
        }
        @Override
        public String toParensGentzen() {
            return "(" + toGentzen() + ")";
        }
        @Override
        public java.util.List<ExpressionType> getChildren() {
	        return java.util.List.of(type);
        }
        @Override
        public ExpressionType substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
            return new Box(type.substitute(substitutions));
        }
        @Override
        public ExpressionType substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
            return new Box(type.substituteTypeParams(substitutions));
        }
        @Override
        public Map<TypeVar, HasTypeVars<?>> unify(ExpressionType other, Scope scope) throws TypeUnificationException {
            if (other instanceof TypeVar tv) {
                return tv.unify(this, scope);
            } else if (other instanceof CustomType || other instanceof Apply) {
                return other.unify(this, scope);
            } else if (other instanceof Box t) {
                return type.unify(t.type, scope);
            } else {
                throw new TypeUnificationException(this, other);
            }
        }
        @Override
        public Optional<Kind> kindCheck(Scope scope) throws KindCheckException {
            type.kindCheck(scope).orElse(Kind.CONCRETE).expectConcrete("type argument for []");
            return Optional.of(Kind.CONCRETE);
        }
    }

    public record Atomic(String name) implements ExpressionType {
        @Override
        public String toGentzen() {
            return "!" + name;
        }
        @Override
        public java.util.List<ExpressionType> getChildren() {
	        return java.util.List.of();
        }
        @Override
        public ExpressionType substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
            return this;
        }
        @Override
        public ExpressionType substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
            return this;
        }
        @Override
        public Map<TypeVar, HasTypeVars<?>> unify(ExpressionType other, Scope scope) throws TypeUnificationException {
            if (other instanceof TypeVar tv) {
                return tv.unify(this, scope);
            } else if (other instanceof CustomType || other instanceof Apply) {
                return other.unify(this, scope);
            } else if (other instanceof Atomic t && name.equals(t.name())) {
                return Map.of();
            } else {
                throw new TypeUnificationException(this, other);
            }
        }
        @Override
        public Optional<Kind> kindCheck(Scope scope) throws KindCheckException {
            return Optional.of(Kind.CONCRETE);
        }
    }

    public record RuleBodyType(CompileTimeExpression<?> body) implements ExpressionType {
		@Override
		public String toGentzen() {
			return "{" + body.toGentzen() + "}";
		}

		@Override
		public java.util.List<ExpressionType> getChildren() {
			return java.util.List.of();
		}

		@Override
		public ExpressionType substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
			return this;
		}

		@Override
		public ExpressionType substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
			return this;
		}

		@Override
		public Map<TypeVar, HasTypeVars<?>> unify(ExpressionType other, Scope scope)
				throws TypeUnificationException {
			if (other instanceof TypeVar tv) {
                return tv.unify(this, scope);
            } else if (other instanceof CustomType || other instanceof Apply) {
                return other.unify(this, scope);
            } else if (other instanceof RuleBodyType t && body.equals(t.body())) {
                // TODO this has to be smarter!
                // I guess this causes all kinds of issues...
                // Especially if we allow type variables inside rule body types...!
                return Map.of();
            } else {
                throw new TypeUnificationException(this, other);
            }
		}

		@Override
		public Optional<Kind> kindCheck(Scope scope) throws KindCheckException {
		    return kindCheck(scope, Optional.empty());
        }

		public Optional<Kind> kindCheck(Scope scope, Optional<RuleSignature> expectedSignature) throws KindCheckException {
		    try {
		        CompileTimeExpression.TypeCheckResult tcr =
					body instanceof CompileTimeExpression.Continuation c
					? c.typeCheck(CompileTimeExpression.ExpressionKind.RULE, scope, expectedSignature)
					: body.typeCheck(CompileTimeExpression.ExpressionKind.RULE, scope);
				switch (tcr) {
				    case CompileTimeExpression.TypeCheckResult.RuleKindExpression rk -> {
						return Optional.of(new Kind.RuleKind(rk.type()));
					}
					case CompileTimeExpression.TypeCheckResult.RuleKindTypeVarExpression _ -> {
					    throw new KindCheckException("cannot deduce the kind of " + toGentzen());
					}
					case CompileTimeExpression.TypeCheckResult.VariableKindExpression _ -> {
					    throw new KindCheckException("the rule body type " + toGentzen() + " must be a rule, but got a variable");
					}
				}
			} catch (TypeCheckException ex) {
			    throw new KindCheckException(ex);
			}
		}

    }

    public sealed interface PossibleCustomType extends ExpressionType permits Apply, CustomType {
        boolean isCustomType(String name);
        Optional<String> getCustomTypeName();
        Optional<ExpressionType> applyAlias(Scope scope);
    }

    public record Apply(ExpressionType highOrderType, ExpressionType arg) implements PossibleCustomType {
        @Override
        public String toGentzen() {
            return highOrderType.toGentzen() + " " + arg.toParensGentzen();
        }
        @Override
        public String toParensGentzen() {
            return "(" + toGentzen() + ")";
        }
        @Override
        public java.util.List<ExpressionType> getChildren() {
	        return java.util.List.of(highOrderType, arg);
        }
        @Override
        public Map<PossibleCustomType, Boolean> getCustomTypesAndPositivity() {
            return Map.of(this, true);
        }
        @Override
        public ExpressionType substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
            return new Apply(highOrderType.substitute(substitutions), arg.substitute(substitutions));
        }
        @Override
        public ExpressionType substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
            return new Apply(highOrderType.substituteTypeParams(substitutions), arg.substituteTypeParams(substitutions));
        }
        @Override
        public Map<TypeVar, HasTypeVars<?>> unify(ExpressionType other, Scope scope) throws TypeUnificationException {
            if (other instanceof Apply a) {
                var thisAliasApplied = applyAlias(scope);
                var otherAliasApplied = applyAlias(scope);
                if (thisAliasApplied.isPresent() && otherAliasApplied.isPresent()) {
                    try {
                        return thisAliasApplied.get().unify(other, scope);
                    } catch (TypeUnificationException _) {
                        return thisAliasApplied.get().unify(otherAliasApplied.get(), scope);
                    }
                } else if (thisAliasApplied.isPresent()) {
                    return thisAliasApplied.get().unify(other, scope);
                } else if (otherAliasApplied.isPresent()) {
                    return this.unify(otherAliasApplied.get(), scope);
                } else {
                    var substitutionsHot = highOrderType.unify(a.highOrderType, scope);
                    var substitutionsArg = arg.unify(a.arg, scope);
                    return mergeUnification(substitutionsHot, substitutionsArg, scope);
                }
            } else {
                var aliasApplied = applyAlias(scope);
                if (aliasApplied.isPresent()) {
                    return aliasApplied.get().unify(other, scope);
                } else if (other instanceof TypeVar tv) {
                    return tv.unify(this, scope);
                } else if (other instanceof CustomType ct) {
                    return ct.unify(this, scope);
                } else {
                    throw new TypeUnificationException(this, other);
                }
            }
        }
        private static record FullApplication(ExpressionType highOrderType, java.util.List<ExpressionType> args) {}
        private FullApplication getFullApplication() {
            var args = new ArrayList<ExpressionType>();
            ExpressionType type = this;
            while (type instanceof Apply a) {
                type = a.highOrderType;
                args.addFirst(a.arg);
            }
            return new FullApplication(type, args);
        }
        public Optional<ExpressionType> applyAlias(Scope scope) {
            var thisFull = getFullApplication();
            if (thisFull.highOrderType instanceof CustomType ct) {
                var resolvedType = scope.resolveType(ct.name);
                if (resolvedType.isPresent() && resolvedType.get() instanceof TypeAlias alias) {
                    if (alias.params().size() <= thisFull.args().size() && alias.body().isPresent()) {
                        Map<String, ExpressionType> subs = new HashMap<>();
                        for (var i = 0; i < alias.params().size(); i++) {
                            subs.put(alias.params().get(i), thisFull.args().get(i));
                        }
                        var appliedType = alias.body().get().substituteTypeParams(subs);
                        for (var i = alias.params().size(); i < thisFull.args().size(); i++) {
                            appliedType = new Apply(appliedType, thisFull.args().get(i));
                        }
                        return Optional.of(appliedType);
                    }
                }
            }
            return Optional.empty();
        }
        @Override
        public Optional<Kind> kindCheck(Scope scope) throws KindCheckException {
            var hotKind = highOrderType.kindCheck(scope);
            switch (hotKind.get()) {
                case Kind.RuleKind(var _) -> {
                    throw new KindCheckException("attempted to use a rule body type as a high order type");
                }
                case Kind.TypeKind(var subkinds) -> {
                    if (subkinds.size() == 0) {
                        throw new KindCheckException("high order type " + highOrderType.toGentzen() + " : " + hotKind.get().toKindNotation() + " received too many arguments");
                    } else {
                        var paramKind = subkinds.get(0);
                        switch (paramKind) {
                            case Kind.TypeKind _ -> {
                                var argKind = arg.kindCheck(scope);
                                if (argKind.isPresent()) {
                                    if (!argKind.get().equals(paramKind)) {
                                        throw new KindCheckException(
                                            "high order type " + highOrderType.toGentzen()
                                            + " received an invalid type argument: expected kind "
                                            + paramKind.toKindNotation() + ", got " + arg.toGentzen() + " : " + argKind.get().toKindNotation()
                                        );
                                    }
                                }
                            }
                            case Kind.RuleKind(var ruleSignature) -> {
                                var argKind = arg instanceof RuleBodyType rbt
                                    ? rbt.kindCheck(scope, Optional.of(ruleSignature))
                                    : arg.kindCheck(scope);
                                if (argKind.isPresent()) {
                                    if (argKind.get() instanceof RuleKind rk) {
                                        try {
                                            rk.ruleSignature().unify(ruleSignature, scope);
                                        } catch (TypeUnificationException ex) {
                                            throw new KindCheckException(ex);
                                        }
                                    } else {
                                        throw new KindCheckException("expected a rule body type of kind {" + ruleSignature.toGentzen() + "}, but got " + arg.toGentzen() + " : " + argKind.get().toKindNotation());
                                    }
                                }
                            }
                        }
                        return Optional.of(new Kind.TypeKind(subkinds.subList(1, subkinds.size())));
                    }
                }
            }
        }
        @Override
        public boolean isCustomType(String name) {
            return highOrderType instanceof PossibleCustomType pct && pct.isCustomType(name);
        }
        @Override
        public Optional<String> getCustomTypeName() {
            if (highOrderType instanceof PossibleCustomType pct) {
                return pct.getCustomTypeName();
            } else {
                return Optional.empty();
            }
        }
    }

    public record CustomType(String name) implements PossibleCustomType {
        @Override
        public String toGentzen() {
            return name;
        }
        @Override
        public String toParensGentzen() {
            return name;
        }
        @Override
        public java.util.List<ExpressionType> getChildren() {
	        return java.util.List.of();
        }
        @Override
        public Map<PossibleCustomType, Boolean> getCustomTypesAndPositivity() {
            return Map.of(this, true);
        }
        @Override
        public ExpressionType substitute(Map<TypeVar, ? extends HasTypeVars<?>> substitutions) {
            return this;
        }
        @Override
        public ExpressionType substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
            if (substitutions.containsKey(name)) {
                var result = substitutions.get(name);
                switch (result) {
                    case ExpressionType et -> {
                        return et;
                    }
                    case CompileTimeExpression<?> e -> {
                        return new RuleBodyType(e);
                    }
                    default -> {
                        throw new RuntimeException("cannot substitute " + this.toGentzen() + " with " + result.toGentzen());
                    }
                }
            } else {
                return this;
            }
        }
        @Override
        public Map<TypeVar, HasTypeVars<?>> unify(ExpressionType other, Scope scope) throws TypeUnificationException {
            if (other instanceof CustomType ct && this.name.equals(ct.name())) {
                return Map.of();
            } else if (other instanceof PossibleCustomType pct) {
                var thisAliasApplied = applyAlias(scope);
                var otherAliasApplied = pct.applyAlias(scope);
                if (thisAliasApplied.isPresent() && otherAliasApplied.isPresent()) {
                    try {
                        return thisAliasApplied.get().unify(other, scope);
                    } catch (TypeUnificationException _) {
                        return thisAliasApplied.get().unify(otherAliasApplied.get(), scope);
                    }
                } else if (thisAliasApplied.isPresent()) {
                    return thisAliasApplied.get().unify(other, scope);
                } else if (otherAliasApplied.isPresent()) {
                    return this.unify(otherAliasApplied.get(), scope);
                } else {
                    throw new TypeUnificationException(this, other);
                }
            } else {
                var aliasApplied = applyAlias(scope);
                if (aliasApplied.isPresent()) {
                    return aliasApplied.get().unify(other, scope);
                } else if (other instanceof TypeVar) {
                    return other.unify(this, scope);
                } else {
                    throw new TypeUnificationException(this, other);
                }
            }
        }
        public Optional<ExpressionType> applyAlias(Scope scope) {
            var resolvedType = scope.resolveType(name);
            if (resolvedType.isPresent() && resolvedType.get() instanceof TypeAlias alias && alias.getParams().size() == 0) {
                return alias.body();
            } else {
                return Optional.empty();
            }
        }
        @Override
        public Optional<Kind> kindCheck(Scope scope) throws KindCheckException {
            var resolvedType = scope.resolveType(name);
            if (resolvedType.isEmpty()) {
                throw new KindCheckException("unknown type " + name);
            }

            var rt = resolvedType.get();
            if (rt.ruleKind().isPresent()) {
                return Optional.of(new Kind.RuleKind(rt.ruleKind().get()));
            }

            var params = rt.getParams();
            if (params.size() == 0) {
                return Optional.of(Kind.CONCRETE);
            }

            var subkinds = new ArrayList<Kind>();
            for (var param : params) {
                switch (param) {
                    case DefinedType.TypeParam.ValueParam(var _, var _) -> {
                        throw new KindCheckException("value parameters are not yet supported");
                    }
                    case DefinedType.TypeParam.ParamWithKind(var _, var kind) -> {
                        subkinds.add(kind);
                    }
                }
            }
            return Optional.of(new Kind.TypeKind(subkinds));
        }
        @Override
        public boolean isCustomType(String name) {
            return this.name.equals(name);
        }
        @Override
        public Optional<String> getCustomTypeName() {
            return Optional.of(name);
        }
    }
}

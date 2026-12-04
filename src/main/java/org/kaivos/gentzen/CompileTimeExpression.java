package org.kaivos.gentzen;

import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import org.antlr.v4.runtime.Token;
import org.kaivos.gentzen.ExpressionType.RuleBodyType;
import org.kaivos.gentzen.exceptions.TypeCheckException;
import org.kaivos.gentzen.exceptions.TypeUnificationException;

public sealed interface CompileTimeExpression<E extends Expression> extends HasTypeVars<CompileTimeExpression<?>> {
    public enum ExpressionKind {
        VARIABLE,
        RULE,
        UNKNOWN
    }

    public record Unification(
        Map<ExpressionType.TypeVar, HasTypeVars<?>> unification,
        Map<String, RuleSignature> resolvedRuleSignatures
    ) {
        public static Unification empty() {
            return new Unification(Map.of(), Map.of());
        }

        public Unification withoutRuleSignatures(Collection<String> droppedRuleSignatures) {
            var newRuleSignatures = new HashMap<>(resolvedRuleSignatures);
            newRuleSignatures.keySet().removeAll(droppedRuleSignatures);
            return new Unification(unification, newRuleSignatures);
        }

        public Unification addResolvedRuleSignature(String rule, RuleSignature ruleSignature) {
            var newRuleSignatures = new HashMap<>(resolvedRuleSignatures);
            newRuleSignatures.put(rule, ruleSignature);
            return new Unification(unification, newRuleSignatures);
        }

        public Unification mergeWith(Unification other, Scope scope) throws TypeUnificationException {
            var newTypeUnification = ExpressionType.mergeUnification(unification, other.unification(), scope);
            var newRrs = new HashMap<>(resolvedRuleSignatures);
            for (var rule : other.resolvedRuleSignatures().keySet()) {
                if (resolvedRuleSignatures.containsKey(rule)) {
                    var ruleUnification =
                        resolvedRuleSignatures.get(rule)
                        .unify(other.resolvedRuleSignatures().get(rule), scope);
                    if (ruleUnification.contextUnification().size() > 0) {
                        throw new RuntimeException(
                            "Unification.resolvedRuleSignatures should not contain any free variables"
                            + " and context unification should be empty, but it is not!"
                            + " Rule 1: " + resolvedRuleSignatures.get(rule).toGentzen()
                            + ", rule 2: " + other.resolvedRuleSignatures().get(rule).toGentzen()
                        );
                    }
                    newTypeUnification = ExpressionType.mergeUnification(
                        newTypeUnification,
                        ruleUnification.typeUnification(),
                        scope
                    );
                    newRrs.put(rule, resolvedRuleSignatures.get(rule).substitute(newTypeUnification));
                } else {
                    newRrs.put(rule, other.resolvedRuleSignatures().get(rule));
                }
            }
            return new Unification(newTypeUnification, newRrs);
        }
    }

    public sealed interface TypeCheckResult {
        ExpressionKind getExpressionKind();
        Unification getUnification();

        public record RuleKindExpression(Scope.ResolvedRule type, Unification unification) implements TypeCheckResult {
			@Override
			public ExpressionKind getExpressionKind() {
				return ExpressionKind.RULE;
			}

			@Override
			public Unification getUnification() {
				return unification;
			}
        }
        public record RuleKindTypeVarExpression(ExpressionType.TypeVar type, Unification unification) implements TypeCheckResult {
			@Override
			public ExpressionKind getExpressionKind() {
				return ExpressionKind.RULE;
			}

			@Override
			public Unification getUnification() {
				return unification;
			}
        }
        public record VariableKindExpression(RuleSignature.SequentParameter type, Unification unification) implements TypeCheckResult {
            @Override
			public ExpressionKind getExpressionKind() {
				return ExpressionKind.VARIABLE;
			}

			@Override
			public Unification getUnification() {
				return unification;
			}
        }
    }

    public sealed interface RuleName<Ee extends Expression> extends CompileTimeExpression<Ee> permits Symbol, TypeVar {}
    E toExpression();

    TypeCheckResult typeCheck(ExpressionKind expectedKind, Scope scope) throws TypeCheckException;

    default String toGentzenParens() {
        return "(" + toGentzen() + ")";
    }

    Token getStart();
    Token getStop();

    public record Pass(RuleName<?> name, List<CompileTimeExpression<?>> args, Token start, Token stop) implements CompileTimeExpression<Expression.Application> {
		@Override
		public Pass substitute(Map<ExpressionType.TypeVar, ? extends HasTypeVars<?>> substitutions) {
		    var nameSubstitution = name.substitute(substitutions);
			if (nameSubstitution instanceof RuleName<?> rn) {
			    return new Pass(rn, args.stream().map(a -> a.substitute(substitutions)).collect(toList()), start, stop);
			} else {
			    throw new RuntimeException("cannot substitute " + nameSubstitution.toGentzen() + " for " + name.toGentzen() + ": expected symbol");
			}
		}

		@Override
		public Pass substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
			return new Pass(name, args.stream().map(a -> a.substituteTypeParams(substitutions)).collect(toList()), start, stop);
		}

		@Override
		public Set<ExpressionType.TypeVar> getTypeVars() {
			return args.stream().flatMap(a -> a.getTypeVars().stream()).collect(toSet());
		}

		@Override
		public String toGentzen() {
			return Stream.concat(
    			Stream.of(name.toGentzen()),
    			args.stream().map(CompileTimeExpression::toGentzenParens)
			).collect(joining(" "));
		}

		@Override
		public Pass withInstance(long instance) {
			return new Pass(name, args.stream().map(a -> a.withInstance(instance)).collect(toList()), start, stop);
		}

		@Override
		public Expression.Application toExpression() {
		    if (name instanceof Symbol s) {
				return new Expression.Application(
				    s.symbol,
					args.stream().map(CompileTimeExpression::toExpression).collect(toList()),
					start,
					stop
				);
			} else {
			    throw new RuntimeException("cannot convert " + toGentzen() + " to an expression");
			}
		}

		@Override
		public TypeCheckResult typeCheck(ExpressionKind expectedKind, Scope scope) throws TypeCheckException {
		    // == 1. Type check the name (type variable or symbol) ==
		    TypeCheckResult ruleNameTcr = name.typeCheck(ExpressionKind.RULE, scope);

			// == 2. If it was found, decide which args are variables and which are premises ==
			List<ExpressionKind> argumentKinds;
			switch (ruleNameTcr) {
			    case TypeCheckResult.RuleKindExpression r -> {
					switch (r.type()) {
					    case Scope.ResolvedRule.KnownRuleSignature krs -> {
							// Good, we know the type of this rule
							var numPremises = krs.signature().above().size();
							var numVariables = args.size() - numPremises;
							argumentKinds = new ArrayList<>();
							argumentKinds.addAll(Collections.nCopies(numVariables, ExpressionKind.VARIABLE));
							argumentKinds.addAll(Collections.nCopies(numPremises, ExpressionKind.RULE));
						}
						case Scope.ResolvedRule.UntypedPremise up -> {
						    // We are out of luck, the type of the premise has not yet been inferred
							argumentKinds = Collections.nCopies(args.size(), ExpressionKind.UNKNOWN);
						}
					}
				}
				case TypeCheckResult.RuleKindTypeVarExpression tve -> {
                    // This is a type variable inside a rule body type, we don't know anything about it
                	argumentKinds = Collections.nCopies(args.size(), ExpressionKind.UNKNOWN);
				}
				case TypeCheckResult.VariableKindExpression v -> {
				    throw new TypeCheckException(
						"error while type checking \"" + name.toGentzen()
						+ "\": cannot pass values to a variable",
						name.getStart(), name.getStop()
					);
				}
			}

			// == 3. Infer the types of the arguments ==
			var inferredTypes = new ArrayList<TypeCheckResult>();
			for (var pair : Utils.zip(args, argumentKinds)) {
			    inferredTypes.add(pair.first().typeCheck(pair.second(), scope));
			}

			// == 4. Merge all unifications ==
			var unification = ruleNameTcr.getUnification();
			for (var inferredTcr : inferredTypes) {
			    try {
			        unification = unification.mergeWith(inferredTcr.getUnification(), scope);
				} catch (TypeUnificationException ex) {
				    throw new TypeCheckException("type mismatch while type checking \"" + name.toGentzen() + "\"", ex, start, stop);
				}
			}

			// == 5. Check if the rule name type is now better known ==
			Optional<RuleSignature> ruleNameSignature;
			switch (ruleNameTcr) {
			    case TypeCheckResult.RuleKindExpression ruleNameRk -> {
					switch (ruleNameRk.type()) {
					    case Scope.ResolvedRule.KnownRuleSignature ruleNameKrs -> {
        					ruleNameSignature = Optional.of(ruleNameKrs.signature());
						}
                        case Scope.ResolvedRule.UntypedPremise ruleNameUp -> {
                            // Check if rule name has been resolved
                            if (unification.resolvedRuleSignatures().containsKey(ruleNameUp.name())) {
                                ruleNameSignature = Optional.of(unification.resolvedRuleSignatures().get(ruleNameUp.name()));
                            } else {
                                ruleNameSignature = Optional.empty();
                            }
                        }
					}
				}
				case TypeCheckResult.RuleKindTypeVarExpression ruleNameTv -> {
				    if (unification.unification().containsKey(ruleNameTv.type())) {
						var substitution = unification.unification().get(ruleNameTv.type());
						if (substitution instanceof RuleBodyType rbt) {
						    // This gets complicated
							var tvTcr = rbt.body().typeCheck(ExpressionKind.RULE, scope);
							switch (tvTcr) {
							    case TypeCheckResult.RuleKindExpression tvRk -> {
									switch (tvRk.type()) {
									    case Scope.ResolvedRule.KnownRuleSignature tvRks -> {
											ruleNameSignature = Optional.of(tvRks.signature());
										}
										case Scope.ResolvedRule.UntypedPremise tvUp -> {
										    ruleNameSignature = Optional.empty();
										}
									}
						        }
								case TypeCheckResult.RuleKindTypeVarExpression tvTv -> {
								    // No recursion here...
								    ruleNameSignature = Optional.empty();
								}
								case TypeCheckResult.VariableKindExpression tvV -> {
                				    throw new TypeCheckException(
                						"error while type checking \"" + name.toGentzen()
                						+ "\": " + ruleNameTv.type().toGentzen()
                                        + " was inferred to be " + rbt.body().toGentzen()
                                        + ", which is a variable: cannot pass values to a variable",
                						name.getStart(), name.getStop()
                					);
								}
							}
						} else {
		                    throw new TypeCheckException(
          						"error while type checking \"" + name.toGentzen()
          						+ "\": " + ruleNameTv.type().toGentzen()
                                + " was inferred to be " + substitution.toGentzen()
                                + ", which is not a rule body type",
          						name.getStart(), name.getStop()
           					);
						}
					} else {
					    ruleNameSignature = Optional.empty();
					}
				}
				case TypeCheckResult.VariableKindExpression ruleNameV -> {
				    throw new RuntimeException("this switch case should never occur");
				}
			}

			// == 6. Perform all subtitutions on args and premises ==
			var argTypes = new HashMap<Integer, RuleSignature.SequentParameter>();
			var premiseTypes = new ArrayList<RuleSignature.Sequent>();
			for (var i = 0; i < inferredTypes.size(); i++) {
			    var inferredTcr = inferredTypes.get(i);
			    switch (inferredTcr) {
					case TypeCheckResult.VariableKindExpression v -> {
					    if (premiseTypes.size() > 0) {
							throw new TypeCheckException(
							    "error while type checking \"" + name.toGentzen()
								+ "\": variable \"" + args.get(i) + "\" appears unexpectedly after a premise", start, stop);
						}
						argTypes.put(i+1, v.type().substitute(unification.unification()));
						continue;
					}
					case TypeCheckResult.RuleKindExpression r -> {
					    switch (r.type()) {
							case Scope.ResolvedRule.KnownRuleSignature krs -> {
							    if (krs.signature().above().size() > 0) {
									throw new TypeCheckException(
					                    "error while type checking premise " + (premiseTypes.size() + 1)
										+ " of \"" + name.toGentzen()
									    + "\": cannot use a rule that has its own premises as a premise: "
										+ krs.signature().toGentzen(),
										start, stop
									);
								}
							    premiseTypes.add(krs.signature().below());
								continue;
							}
							case Scope.ResolvedRule.UntypedPremise up -> {
							    // Maybe we know what it is from unification
								if (unification.resolvedRuleSignatures().containsKey(up.name())) {
								    var signature = unification.resolvedRuleSignatures().get(up.name());
                				    if (signature.above().size() > 0) {
                						throw new TypeCheckException(
                		                    "error while type checking premise " + (premiseTypes.size() + 1)
                							+ " of \"" + name.toGentzen()
                						    + "\": cannot use a rule that has its own premises as a premise: "
                                            + signature.toGentzen(),
                							start, stop
                						);
                					}
								    premiseTypes.add(signature.below());
									continue;
								}
								// Can we take it from rule name's type
								if (ruleNameSignature.isPresent() && premiseTypes.size() < ruleNameSignature.get().above().size()) {
				                    premiseTypes.add(ruleNameSignature.get().above().get(premiseTypes.size()));
                                    continue;
								}
								throw new TypeCheckException(
				                    "error while type checking premise " + (premiseTypes.size() + 1)
         							+ " of \"" + name.toGentzen()
          						    + "\": cannot determine the signature of the premise \""
                                    + up.name() + "\"",
									start, stop
								);
							}
						}
					}
					case TypeCheckResult.RuleKindTypeVarExpression tv -> {
    	                throw new TypeCheckException(
    	                    "error while type checking premise " + (premiseTypes.size() + 1)
 							+ " of \"" + name.toGentzen()
  						    + "\": cannot determine the signature of the premise \""
                            + tv.type().toGentzen() + "\"",
    						start, stop
    					);
					}
				}
			}

			// == 7. Construct the inferred type of the rule ==
			var inferredRuleNameSignature = new RuleSignature(
			    premiseTypes.stream().map(),
				new RuleSignature.Sequent(
				    argTypes,
					Map.of(),
					List.of()
				)
			);

			// 8. If rule name is still an untyped premise, set it's type to our inferred type
			if (ruleNameSignature.isEmpty()
			    && ruleNameTcr instanceof TypeCheckResult.RuleKindExpression rnRk
			    && rnRk.type() instanceof Scope.ResolvedRule.UntypedPremise rnUp) {
				unification = unification.addResolvedRuleSignature(rnUp.name(), inferredRuleNameSignature);
			}

			// 9. Next, construct the inferred type of this expression

		}

		@Override
		public Token getStart() {
            return start;
		}

		@Override
		public Token getStop() {
            return stop;
		}
    }

    public record Continuation(List<String> premises, List<String> params, CompileTimeExpression<?> body, Token start, Token stop) implements CompileTimeExpression<Expression.AnonymousRule> {
		@Override
		public Continuation substitute(Map<ExpressionType.TypeVar, ? extends HasTypeVars<?>> substitutions) {
			return new Continuation(premises, params, body.substitute(substitutions), start, stop);
		}

		@Override
		public Continuation substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
			return new Continuation(premises, params, body.substituteTypeParams(substitutions), start, stop);
		}

		@Override
		public Set<ExpressionType.TypeVar> getTypeVars() {
			return body.getTypeVars();
		}

		@Override
		public String toGentzen() {
			return "[" + params.stream().collect(joining(", ")) + "] " + body.toGentzen();
		}

		@Override
		public Continuation withInstance(long instance) {
			return new Continuation(premises, params, body.withInstance(instance), start, stop);
		}

		@Override
		public Expression.AnonymousRule toExpression() {
			return new Expression.AnonymousRule(premises, params, body.toExpression(), start, stop);
		}

		@Override
		public TypeCheckResult typeCheck(ExpressionKind expectedKind, Scope scope) throws TypeCheckException {
		    return typeCheck(expectedKind, scope, Optional.empty());
		}

		@Override
		public Token getStart() {
			return start;
		}

		@Override
		public Token getStop() {
			return stop;
		}

		public TypeCheckResult typeCheck(ExpressionKind expectedKind, Scope scope, Optional<RuleSignature> expectedSignature) throws TypeCheckException {
		    // == 1. Make the new scope for type checking the body ==
		    Map<String, Scope.ResolvedRule> premiseVars = expectedSignature.isPresent()
				? Utils.enumerate(premises.stream()).collect(toMap(
				    pair -> pair.second(),
					pair -> pair.first() < expectedSignature.get().above().size()
					    ? new Scope.ResolvedRule.KnownRuleSignature(
							new RuleSignature(List.of(), expectedSignature.get().above().get(pair.first()))
						)
						: Scope.ResolvedRule.UntypedPremise.newUntypedPremise(pair.second())
				))
				: premises.stream().collect(toMap(
    				premiseName -> premiseName,
    				premiseName -> Scope.ResolvedRule.UntypedPremise.newUntypedPremise(premiseName)
    			));
			Map<String, RuleSignature.SequentParameter> parameters = expectedSignature.isPresent()
			    ? Utils.enumerate(params.stream()).collect(toMap(
					pair -> pair.second(),
					pair -> expectedSignature.get().below().numberedParams().containsKey(pair.first()+1)
					    ? expectedSignature.get().below().numberedParams().get(pair.first()+1)
						: new RuleSignature.SequentParameter(
						    new ExpressionType.TypeVar(pair.second(), false, Scope.nextCounter()),
        					true // Always input (=non-negated) variable by default
        					// Variadic parameters are not supported unless in the expected signature
        				)
				))
				: params.stream().collect(toMap(
    			    paramName -> paramName,
    				paramName -> new RuleSignature.SequentParameter(
       					new ExpressionType.TypeVar(paramName, false, Scope.nextCounter()),
       					true // Always input (=non-negated) variable by default
       					// Variadic parameters are not supported unless in the expected signature
    				)
    			));
			var newScope = new Scope(scope, premiseVars, Map.of(), parameters);

			// == 2. Type check the body ==
			TypeCheckResult tcr = body.typeCheck(ExpressionKind.RULE, newScope);

			// == 3. Validate that we got a body
			Scope.ResolvedRule rr;
			switch (tcr) {
			    case TypeCheckResult.RuleKindExpression rke -> {
					// OK
					rr = rke.type();
				}
				case TypeCheckResult.RuleKindTypeVarExpression tve -> {
				    throw new TypeCheckException(
						"it is not allowed to use a type variable as the body of a continuation",
						body.getStart(),
						body.getStop()
					);
				}
				case TypeCheckResult.VariableKindExpression vke -> {
				    throw new TypeCheckException(
						"it is not allowed to use a variable as the body of a continuation",
						body.getStart(),
						body.getStop()
					);
				}
			}

			if (rr instanceof Scope.ResolvedRule.KnownRuleSignature krs
			    && krs.signature().below().numberedParams().size() > 0) {
				throw new TypeCheckException(
				    "the body of the continuation was expected to have no numbered parameters, but the inferred type was " + krs.signature().toGentzen(),
					start,
					stop
				);
			}

			if (rr instanceof Scope.ResolvedRule.KnownRuleSignature krs
			    && krs.signature().above().size() > 0) {
				throw new TypeCheckException(
				    "the body of the continuation was expected to have no premises, but the inferred type was " + krs.signature().toGentzen(),
					start,
					stop
				);
			}

			// == 4. Create result ==
			var unification = tcr.getUnification();

			// New premises
			List<RuleSignature.Sequent> newPremises = new ArrayList<>();
			for (int i = 0; i < premises.size(); i++) {
			    var premiseName = premises.get(i);
			    if (unification.resolvedRuleSignatures().containsKey(premiseName)) {
					var premiseType = unification.resolvedRuleSignatures().get(premiseName);
					if (premiseType.above().size() > 0) {
					    throw new TypeCheckException(
							"the premise \"" + premiseName
							+ "\" was expected to have no premises of its own, but the inferred type was "
							+ premiseType.toGentzen(),
							start,
							stop
						);
					}
					newPremises.add(premiseType.below());
				} else if (expectedSignature.isPresent() && i < expectedSignature.get().above().size()) {
				    newPremises.add(expectedSignature.get().above().get(i));
				} else {
				    throw new TypeCheckException("could not infer type for the premise \"" + premiseName + "\"", start, stop);
				}
			}

			// New parameters (add inferred values from free variables of the inferred type)
			Map<Integer, RuleSignature.SequentParameter> newNumberedParameters = new HashMap<>();
			for (int i = 0; i < params.size(); i++) {
			    var paramName = params.get(i);
				if (rr instanceof Scope.ResolvedRule.KnownRuleSignature krs
				    && krs.signature().below().freeVariables().containsKey(paramName)) {
				    newNumberedParameters.put(i+1, krs.signature().below().freeVariables().get(paramName));
				} else {
				    newNumberedParameters.put(i+1, parameters.get(paramName));
				}
			}

			// New free variables (remove variables bound by this continuation)
			Map<String, RuleSignature.SequentParameter> newFreeVariables =
			    rr instanceof Scope.ResolvedRule.KnownRuleSignature krs
				? new HashMap<>(krs.signature().below().freeVariables())
				: new HashMap<>();
			newFreeVariables.keySet().removeAll(params);

			// Return the inferred signature
			return new TypeCheckResult.RuleKindExpression(
			    new Scope.ResolvedRule.KnownRuleSignature(new RuleSignature(
					newPremises,
					new RuleSignature.Sequent(
					    newNumberedParameters,
						newFreeVariables,
						List.of()
					)
				)),
				unification.withoutRuleSignatures(premises)
			);
		}
    }

    public record Symbol(String symbol, Token start, Token stop) implements RuleName<Expression.Symbol> {
		@Override
		public Symbol substitute(Map<ExpressionType.TypeVar, ? extends HasTypeVars<?>> substitutions) {
			return this;
		}

		@Override
		public CompileTimeExpression<?> substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
			if (substitutions.containsKey(symbol)) {
			    var result = substitutions.get(symbol);
				switch (result) {
				    case CompileTimeExpression<?> cet -> {
						return cet;
					}
					default -> {
					    throw new RuntimeException("cannot substitute " + result.toGentzen() + " for " + this.toGentzen());
					}
				}
			} else {
			    return this;
			}
		}

		@Override
		public Set<ExpressionType.TypeVar> getTypeVars() {
			return Set.of();
		}

		@Override
		public String toGentzen() {
			return symbol;
		}

		@Override
		public String toGentzenParens() {
			return symbol;
		}

		@Override
		public Symbol withInstance(long instance) {
			return this;
		}

		@Override
		public Expression.Symbol toExpression() {
			return new Expression.Symbol(symbol, start, stop);
		}

		@Override
		public TypeCheckResult typeCheck(ExpressionKind expectedKind, Scope scope) throws TypeCheckException {
		    switch (expectedKind) {
				case RULE -> {
                    var resolvedRule = scope.resolveRule(symbol);
    				if (resolvedRule.isPresent()) {
    				    return new TypeCheckResult.RuleKindExpression(resolvedRule.get(), Unification.empty());
    				} else {
    				    throw new TypeCheckException("cannot resolve rule \"" + symbol + "\"", start, stop);
    				}
				}
				case VARIABLE -> {
                    var resolvedVariable = scope.resolveVariable(symbol);
    				if (resolvedVariable.isPresent()) {
    				    return new TypeCheckResult.VariableKindExpression(
                            resolvedVariable.get(),
                            Unification.empty()
                        );
    				} else {
    				    throw new TypeCheckException("cannot resolve variable \"" + symbol + "\"", start, stop);
    				}
				}
				case UNKNOWN -> {
				    // Variables have priority since they are defined closer
					// TODO: This might cause some legal expressions to be inferred to have a wrong type
					// The fix is easy though: rename the variable
                    var resolvedVariable = scope.resolveVariable(symbol);
    				if (resolvedVariable.isPresent()) {
    				    return new TypeCheckResult.VariableKindExpression(
                            resolvedVariable.get(),
                            Unification.empty()
                        );
    				}

                    var resolvedRule = scope.resolveRule(symbol);
                    if (resolvedRule.isPresent()) {
                        return new TypeCheckResult.RuleKindExpression(resolvedRule.get(), Unification.empty());
                    }

                    throw new TypeCheckException("cannot resolve symbol \"" + symbol + "\" as a variable or a rule", start, stop);
				}
				case null -> {
				    throw new NullPointerException();
				}
			}
		}

		@Override
		public Token getStart() {
            return start;
		}

		@Override
		public Token getStop() {
            return stop;
		}
    }

    public record TypeVar(ExpressionType.TypeVar typeVar, Token start, Token stop) implements RuleName<Expression> {
		@Override
		public CompileTimeExpression<?> substitute(Map<ExpressionType.TypeVar, ? extends HasTypeVars<?>> substitutions) {
    		if (substitutions.containsKey(typeVar)) {
    		    var result = substitutions.get(typeVar);
    			switch (result) {
    			    case CompileTimeExpression<?> cet -> {
    					return cet;
    				}
    				default -> {
    				    throw new RuntimeException("cannot substitute " + result.toGentzen() + " for " + this.toGentzen());
    				}
    			}
    		} else {
    		    return this;
    		}
		}

		@Override
		public TypeVar substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
			return this;
		}

		@Override
		public Set<ExpressionType.TypeVar> getTypeVars() {
			return Set.of();
		}

		@Override
		public String toGentzen() {
			return typeVar.toGentzen();
		}

		@Override
		public String toGentzenParens() {
			return typeVar.toParensGentzen();
		}

		@Override
		public TypeVar withInstance(long instance) {
			return new TypeVar(typeVar.withInstance(instance), start, stop);
		}

		@Override
		public Expression toExpression() {
			throw new RuntimeException("cannot convert free type variable " + toGentzen() + " to an expression");
		}

		@Override
		public TypeCheckResult typeCheck(ExpressionKind expectedKind, Scope scope) throws TypeCheckException {
		    switch (expectedKind) {
				case RULE, UNKNOWN -> {
				    return new TypeCheckResult.RuleKindTypeVarExpression(typeVar, Unification.empty());
				}
				case VARIABLE -> {
                    throw new TypeCheckException("cannot use type variable " + toGentzen() + " in a variable position", start, stop);
				}
				case null -> {
				    throw new NullPointerException();
				}
			}
		}

		@Override
		public Token getStart() {
            return start;
		}

		@Override
		public Token getStop() {
            return stop;
		}
    }

    public record StringLiteral(String content, Token start, Token stop) implements CompileTimeExpression<Expression.StringLiteral> {
        /** () / (|- $1(.. |\|)) */
        public static final RuleSignature LITERAL_TYPE = new RuleSignature(
            List.of(),
            new RuleSignature.Sequent(
                Map.of(1, new RuleSignature.SequentParameter(new ExpressionType.List(new ExpressionType.Nat()), false)),
                Map.of(),
                List.of()
            )
        );

        @Override
		public StringLiteral substitute(Map<ExpressionType.TypeVar, ? extends HasTypeVars<?>> substitutions) {
			return this;
		}

		@Override
		public StringLiteral substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
			return this;
		}

		@Override
		public Set<ExpressionType.TypeVar> getTypeVars() {
			return Set.of();
		}

		@Override
		public String toGentzen() {
			return content;
		}

		@Override
		public CompileTimeExpression<?> withInstance(long instance) {
			return this;
		}

		@Override
		public Expression.StringLiteral toExpression() {
			return new Expression.StringLiteral(content, start, stop);
		}

		@Override
		public TypeCheckResult typeCheck(ExpressionKind expectedKind, Scope scope) throws TypeCheckException {
		    switch (expectedKind) {
				case RULE, UNKNOWN -> {
				    return new TypeCheckResult.RuleKindExpression(
						new Scope.ResolvedRule.KnownRuleSignature(LITERAL_TYPE),
						Unification.empty()
					);
				}
				case VARIABLE -> {
                    throw new TypeCheckException("cannot use literal " + toGentzen() + " in a variable position", start, stop);
				}
				case null -> {
				    throw new NullPointerException();
				}
			}
		}

		@Override
		public Token getStart() {
            return start;
		}

		@Override
		public Token getStop() {
            return stop;
		}
    }

    public record NaturalLiteral(int content, Token start, Token stop) implements CompileTimeExpression<Expression.NaturalLiteral> {
        /** () / (|- $1(|\|)) */
        public static final RuleSignature LITERAL_TYPE = new RuleSignature(
            List.of(),
            new RuleSignature.Sequent(
                Map.of(1, new RuleSignature.SequentParameter(new ExpressionType.Nat(), false)),
                Map.of(),
                List.of()
            )
        );

        @Override
		public NaturalLiteral substitute(Map<ExpressionType.TypeVar, ? extends HasTypeVars<?>> substitutions) {
			return this;
		}

		@Override
		public NaturalLiteral substituteTypeParams(Map<String, ? extends HasTypeVars<?>> substitutions) {
			return this;
		}

		@Override
		public Set<ExpressionType.TypeVar> getTypeVars() {
			return Set.of();
		}

		@Override
		public String toGentzen() {
			return ""+content;
		}

		@Override
		public CompileTimeExpression<?> withInstance(long instance) {
			return this;
		}

		@Override
		public Expression.NaturalLiteral toExpression() {
			return new Expression.NaturalLiteral(content, start, stop);
		}

		@Override
		public TypeCheckResult typeCheck(ExpressionKind expectedKind, Scope scope) throws TypeCheckException {
		    switch (expectedKind) {
				case RULE, UNKNOWN -> {
				    return new TypeCheckResult.RuleKindExpression(
						new Scope.ResolvedRule.KnownRuleSignature(LITERAL_TYPE),
						Unification.empty()
					);
				}
				case VARIABLE -> {
                    throw new TypeCheckException("cannot use literal " + toGentzen() + " in a variable position", start, stop);
				}
				case null -> {
				    throw new NullPointerException();
				}
			}
		}

		@Override
		public Token getStart() {
            return start;
		}

		@Override
		public Token getStop() {
            return stop;
		}
    }
}

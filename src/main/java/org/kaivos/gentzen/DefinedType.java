package org.kaivos.gentzen;

import java.util.List;
import java.util.Optional;

public sealed interface DefinedType permits TypeAlias, TypeAlias.AliasParam, Typeclass, DefinedType.DefinedTypeImpl {
    String getName();
    List<? extends TypeParam> getParams();
    default Optional<RuleSignature> ruleKind() {
        return Optional.empty();
    }

    default String toGentzen() {
        String result = getName();
        for (var param : getParams()) {
            result += " " + param.toGentzen();
        }
        return result;
    }

    public sealed interface TypeParam {
        String toGentzen();
        public record ParamWithKind(
            String name,
            Kind kind
        ) implements TypeParam {
            @Override
            public String toGentzen() {
                return "[" + name + (" " + kind.toGentzen()).strip() + "]";
            }
            public DefinedType toDefinedType() {
                switch (kind) {
                    case Kind.TypeKind tk -> {
                        return new DefinedTypeImpl(
                            name,
                            tk.subkinds().stream().map(sk -> new ParamWithKind("_", sk)).toList(),
                            Optional.empty()
                        );
                    }
                    case Kind.RuleKind rk -> {
                        return new DefinedTypeImpl(
                            name,
                            List.of(),
                            Optional.of(rk.ruleSignature())
                        );
                    }
                }
            }
        }

        public record ValueParam(
            String name,
            RuleSignature type
        ) implements TypeParam {
            @Override
            public String toGentzen() {
                return "{" + name + " : " + type.toGentzen() + "}";
            }
        }
    }

    public static record DefinedTypeImpl(String name, List<? extends TypeParam> params, Optional<RuleSignature> ruleSignature) implements DefinedType {
		@Override
		public String getName() {
			return name;
		}

		@Override
		public List<? extends TypeParam> getParams() {
			return params;
		}

		public Optional<RuleSignature> ruleKind() {
		    return ruleSignature;
		}

    }
}

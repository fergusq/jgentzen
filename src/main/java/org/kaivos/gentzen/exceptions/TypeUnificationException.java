package org.kaivos.gentzen.exceptions;

import org.kaivos.gentzen.Type;

public class TypeUnificationException extends Exception {

    private Type type1;
    private Type type2;

    public TypeUnificationException(Type type1, Type type2) {
        super(
            "cannot unify " + type1.toGentzen() + " with " + type2.toGentzen()
        );
        this.type1 = type1;
        this.type2 = type2;
    }

    public TypeUnificationException(
        String message,
        Type type1,
        Type type2
    ) {
        super(message + ": cannot unify " + type1.toGentzen() + " with " + type2.toGentzen());
        this.type1 = type1;
        this.type2 = type2;
    }

    public Type getType1() {
        return type1;
    }

    public Type getType2() {
        return type2;
    }
}

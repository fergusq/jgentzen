; add : () / ($1(|\|), $2(|\|) |- $3(|\|));
(define (g/add a b out) (out (+ a b)))

; sub : () / ($1(|\|), $2(|\|) |- $3(|\|));
(define (g/sub a b out) (max 0 (out (- a b))))

; mul : () / ($1(|\|), $2(|\|) |- $3(|\|));
(define (g/mul a b out) (out (* a b)))

; div : () / ($1(|\|), $2(|\|) |- $3(|\|));
(define (g/div a b out) (out (div a b)))

; mod : () / ($1(|\|), $2(|\|) |- $3(|\|));
(define (g/mod a b out) (out (mod a b)))

; pow : () / ($1(|\|), $2(|\|) |- $3(|\|));
(define (g/pow a b out) (out (expt a b)))

; pred : () / ($1(|\|) |- $2(|\|));
(define (g/pred n out) (out (max 0 (- n 1))))

; outnat : () / ($1(iosys), $2(|\|) |- $3(++));
(define (g/outnat iosys nat output)
    (display nat)
    (output 'unit))

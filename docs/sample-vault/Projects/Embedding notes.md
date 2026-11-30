Looma ranks passages by cosine similarity between the query vector $q$ and each passage vector $p$:

$$
\operatorname{sim}(q, p) = \frac{q \cdot p}{\lVert q \rVert \, \lVert p \rVert}
$$

A note scores as well as its best passage:

$$
\operatorname{score}(q, n) = \max_{p \in n} \operatorname{sim}(q, p)
$$

```kotlin
fun dot(a: FloatArray, b: FloatArray): Float {
	var dot = 0f
	for (i in a.indices) dot += a[i] * b[i]
	return dot // inputs are unit vectors
}
```

Back to [[Looma roadmap]].

#research #search

# Kairo Formal Specification & Operational Semantics

**Document Code:** SPEC-KAIRO-2026-V1  
**Target Architecture:** Java SE 17+ (LTS) / Android API 21+ / RFC-6455 WebSockets  
**Subject:** Formal Syntax, Typing Judgments, Operational Semantics, and Verification Proofs  

---

## 1. Mathematical Notation & Foundations

Let:
* $\mathcal{I} = \text{KairoId}$ be the countable set of unique structural identifiers.
* $\mathcal{K}_{\text{stable}} = \text{StableKey}$ be the set of persistent identity keys.
* $\Sigma_{\text{types}}$ be the signature of registered component types.
* $\mathcal{V}$ be the universe of untyped runtime values ($\text{String} \cup \text{Number} \cup \text{Boolean} \cup \text{List}\langle \mathcal{V} \rangle \cup \text{Map}\langle \text{String}, \mathcal{V} \rangle$).
* $\mathcal{S}$ be the set of reactive states $\sigma: \text{Identifier} \to \mathcal{V}$.

---

## 2. Abstract Syntax of Kairo Intermediate Representation (IR)

### 2.1 Grammar of Nodes

An IR tree $T$ is defined inductively:

$$T ::= \text{Node}(\iota, \kappa, \tau, \mathcal{P}, \mathcal{E}, \vec{T})$$

where:
* $\iota \in \mathcal{I}$ is the ephemeral instance identifier.
* $\kappa \in \mathcal{K}_{\text{stable}} \cup \{\bot\}$ is the optional stable key.
* $\tau \in \Sigma_{\text{types}}$ is the component classifier.
* $\mathcal{P}: \text{Name} \to \text{Expr}$ is the property dictionary.
* $\mathcal{E}: \text{EventName} \to \text{Action}$ is the event dispatcher map.
* $\vec{T} = \langle T_1, T_2, \dots, T_k \rangle$ is the sequence of subtrees.

### 2.2 Grammar of Property Expressions

$$\text{Expr} ::= c \mid x \mid e_1 \oplus e_2 \mid \neg e \mid e_1 \,?\, e_2 : e_3 \mid e_1 \mathbin{??} e_2 \mid f(\vec{e})$$

where $c \in \mathcal{V}$ is a literal constant, $x \in \text{Var}$ is an identifier bound in the lexical scope, and $\oplus \in \{+, -, \times, \div, ==, \neq, <, \le, >, \ge, \land, \lor\}$.

---

## 3. Typing Judgments & Semantic Validation

Let $\Gamma$ be the typing environment mapping variables to their static types:

$$\Gamma: \text{Var} \to \text{Type}$$

and let $\Delta_{\text{registry}}$ be the component descriptor catalog mapping tag $\tau$ to its component signature:

$$\Delta_{\text{registry}}(\tau) = \langle \text{Props}_{\text{spec}}, \text{Policy}_{\text{children}}, \text{Events}_{\text{spec}} \rangle$$

### 3.1 Well-Formedness of Component Nodes

$$\frac{
  \Delta_{\text{registry}}(\tau) = \langle \text{Props}_{\text{spec}}, \text{Policy}, \text{Events}_{\text{spec}} \rangle \quad
  \forall (p \mapsto e) \in \mathcal{P}, \, \Gamma \vdash e : \text{Props}_{\text{spec}}(p) \quad
  \text{Policy}(\vec{T}) = \text{valid}
}{
  \Gamma, \Delta_{\text{registry}} \vdash \text{Node}(\iota, \kappa, \tau, \mathcal{P}, \mathcal{E}, \vec{T}) : \text{ComponentTree}
}$$

### 3.2 Children Policy Enforcement

$$\text{Policy}(\vec{T}) = \begin{cases}
  |\vec{T}| = 0, & \text{if } \text{ChildrenPolicy} = \text{NONE} \quad (\text{e.g., } \text{Text}, \text{Input}) \\
  |\vec{T}| \le 1, & \text{if } \text{ChildrenPolicy} = \text{SINGLE} \quad (\text{e.g., } \text{Scroll}, \text{Card}) \\
  |\vec{T}| \ge 0, & \text{if } \text{ChildrenPolicy} = \text{MULTIPLE} \quad (\text{e.g., } \text{Column}, \text{Row}) \\
  \forall t \in \vec{T}, \, \text{type}(t) \in \Sigma_{\text{template}}, & \text{if } \text{ChildrenPolicy} = \text{TEMPLATE} \quad (\text{e.g., } \text{List}, \text{Slot})
\end{cases}$$

Violation of any clause emits a compile-time `Diagnostic` with severity `ERROR` and aborts compilation before mount.

---

## 4. State Automaton of the Runtime Lifecycle

The lifecycle of an active `KairoRuntime` instance progresses through a deterministic finite automaton:

$$\mathcal{M}_{\text{runtime}} = \langle \mathcal{Q}, \Sigma_{\text{trans}}, \delta, q_0, \mathcal{F} \rangle$$

* **States $\mathcal{Q}$:** $\{\text{UNMOUNTED}, \text{MOUNTING}, \text{MOUNTED}, \text{RECONCILING}, \text{UNMOUNTING}, \text{DISPOSED}\}$
* **Initial State $q_0$:** $\text{UNMOUNTED}$
* **Terminal States $\mathcal{F}$:** $\{\text{DISPOSED}\}$

```
                 mount()                  frame committed
  [ UNMOUNTED ] ---------> [ MOUNTING ] -------------------> [ MOUNTED ]
       ▲                         │                             │     ▲
       │                         │ error                       │     │
       │                         ▼                             │     │
       │ unmount()         [ UNMOUNTING ] <────────────────────┘     │
       └─────────────────────────┘      unmount()                    │
       │                                                             │
       │ recompute() triggered                                       │
       └────────────────────── [ RECONCILING ] ──────────────────────┘
                                  (max passes = 8)
       
       destroy() from ANY state ──▶ [ DISPOSED ] (Terminal)
```

### Transition Relation Table $\delta$

| Current State $q$ | Input Event $e$ | Next State $q'$ | Side Effects |
|---|---|---|---|
| `UNMOUNTED` | `mount()` | `MOUNTING` | Mounts root, initializes lifecycle, binds controller |
| `MOUNTING` | `commitFrame()` | `MOUNTED` | Dispatches initial patches, notifies frame listeners |
| `MOUNTING` | `exception` | `UNMOUNTING` | Rolls back staging maps, unmounts partially created nodes |
| `MOUNTED` | `stateChanged()` | `RECONCILING` | Re-evaluates dirty DAG expressions, runs linear diff |
| `RECONCILING`| `frameCommitted`| `MOUNTED` | Emits `RenderPatch` batch, updates `patchHistory` |
| `RECONCILING`| `recompute()` | `RECONCILING` | Bounded re-entrancy ($passes \le 8$); throws if exceeded |
| `MOUNTED` | `unmount()` | `UNMOUNTING` | Calls `onExit()`, disposes node subscriptions |
| `UNMOUNTING`| `complete` | `UNMOUNTED` | Clears virtual tree, recycles pool IDs |
| $*$ | `destroy()` | `DISPOSED` | Closes schedulers, clears offline queues, idempotently halts |
| `DISPOSED` | $*$ | `ERROR` | Throws `IllegalStateException("Cannot operate on destroyed runtime")` |

---

## 5. Denotational Semantics of Tree Reconciliation

Let $\mathcal{V}_{\text{tree}}$ be the set of instantiated `VirtualNode` trees, and let $\mathcal{P}^*$ be the monoid of patch instruction lists under list concatenation $\cdot$ with identity $\varepsilon = []$.

The reconciliation function:

$$\mathcal{D}_{\text{diff}}: (\mathcal{V}_{\text{tree}} \cup \{\bot\}) \times (\mathcal{V}_{\text{tree}} \cup \{\bot\}) \to \mathcal{P}^*$$

satisfies the following equivalence relation:

$$\forall T_1, T_2 \in \mathcal{V}_{\text{tree}}, \quad \text{Apply}(\text{Apply}(\emptyset, T_1), \mathcal{D}_{\text{diff}}(T_1, T_2)) \equiv T_2$$

meaning that applying the patches generated by diffing $T_1$ and $T_2$ to the renderer state resulting from $T_1$ produces a visual state identical to mounting $T_2$ from scratch.

---

## 6. Layout Denotation & Constraint Solving

Let $\mathcal{C}_{\text{box}}$ denote the layout constraint:

$$\mathcal{C}_{\text{box}} = \langle [W_{\min}, W_{\max}], [H_{\min}, H_{\max}] \rangle$$

The layout engine computes a bounding box:

$$\mathcal{B}(T) = \langle X, Y, W, H \rangle$$

satisfying:

$$W_{\min} \le W \le W_{\max} \quad \land \quad H_{\min} \le H \le H_{\max}$$

### Flexbox Distribution Rule

For a `Row` or `Column` container with children sequence $\langle t_1, \dots, t_n \rangle$ and main-axis gap $g$:

$$\sum_{i=1}^n W(t_i) + (n - 1) \cdot g \le W_{\max}$$

If flex weights $w_i > 0$ are declared on items, remaining free space $\Phi$ is partitioned deterministically:

$$\Phi = W_{\max} - \left( \sum_{i \notin \text{Flex}} W(t_i) + (n - 1) \cdot g \right)$$

$$W(t_k) = \Phi \cdot \frac{w_k}{\sum_{j \in \text{Flex}} w_j}$$

---

## 7. Operational Semantics of Offline Queue WAL

The state of the offline queue is represented by a tuple:

$$\mathcal{Q} = \langle \mathcal{A}_{\text{pending}}, \mathcal{A}_{\text{deadLetter}}, \mu_{\text{status}}, \kappa_{\text{online}} \rangle$$

where $\mathcal{A} \subseteq \text{OfflineAction}$, $\mu_{\text{status}} \in \{\text{IDLE}, \text{SYNCING}, \text{ERROR}\}$, and $\kappa_{\text{online}} \in \{\text{true}, \text{false}\}$.

### Action Enqueueing Rule

$$\frac{
  a = \langle \text{id}, \text{type}, \text{payload}, t_{\text{timestamp}}, \pi_{\text{policy}} \rangle \quad
  \text{WriteToDisk}(a) = \text{ok}
}{
  \langle \mathcal{A}, \mathcal{D}, \mu, \kappa \rangle \xrightarrow{\text{enqueue}(a)} \langle \mathcal{A} \cup \{ a \}, \mathcal{D}, \mu, \kappa \rangle
}$$

### Coalescing Reduction

If $\pi_{\text{policy}} = \text{COALESCE\_LATEST}$:

$$\langle \mathcal{A} \cup \{ a_1(\text{key}, v_1) \}, \mathcal{D}, \mu, \kappa \rangle \xrightarrow{\text{enqueue}(a_2(\text{key}, v_2))} \langle \mathcal{A} \cup \{ a_2(\text{key}, v_2) \}, \mathcal{D}, \mu, \kappa \rangle$$

### Flusher Replay with Exponential Backoff

For failed network dispatches with attempt counter $k$:

$$t_{\text{backoff}}(k) = \min\left(t_{\max}, t_{\text{base}} \cdot 2^{\min(k, 6)}\right)$$

Guarantees network partition tolerance without server starvation.

# Curso 05 — State and Reactivity

**Objetivo:** Compreender o fluxo reativo do Kairo — desde `@UIState` em `KairoScreen` até `State<T>`, `Derived<T>`, `ObservableList<T>` e transações atómicas sem *glitches*.

---

## Videoaulas

1. **Aula 5.1 — Do estado imperativo ao estado declarativo** (12 min): Por que nunca manipulamos nós visuais manualmente.
2. **Aula 5.2 — `@UIState` vs `State<T>` + `Derived<T>`** (15 min): Quando usar cada abordagem.
3. **Aula 5.3 — Transações e `ObservableList<T>`** (13 min): Evitar re-renders intermédios com `State.transaction(...)`.

---

## Exemplo Prático

```java
package com.academy.state;

import dev.kairo.state.Derived;
import dev.kairo.state.ObservableList;
import dev.kairo.state.State;

public final class CartModel {
    public final State<Double> discountRate = State.of(0.10);
    public final ObservableList<Double> prices = ObservableList.of();

    public final Derived<Double> total = Derived.derive(() -> {
        double sum = 0.0;
        for (Double price : prices.snapshot()) {
            sum += price;
        }
        return sum * (1.0 - discountRate.get());
    });

    public void applyBulkPromo(double newItemPrice, double newDiscount) {
        State.transaction(() -> {
            prices.add(newItemPrice);
            discountRate.set(newDiscount);
        });
    }
}
```

---

## Exercícios

1. Cria um `Derived<String>` que dependa de dois `State<String>` (`firstName` e `lastName`) e observa que ele só recalcula quando um dos dois muda.
2. Escreve uma função que atualiza 3 estados dentro de `State.transaction(...)` e confirma que os listeners são notificados uma única vez.

---

## Mini-Projeto do Módulo

**Calculadora de Orçamento Reativa**: Lista de itens com preço e quantidade, taxa de IVA configurável e total derivado em tempo real.

## Ligação ao Projeto Final

Implementa os contadores reativos (tarefas totais, concluídas e filtragem instantânea) no **Kairo TaskFlow**.

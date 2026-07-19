# 0012. Strategy for discounts, Decorator for add-ons

## Context
pricing-service has two different kinds of "pluggable behavior" to model:

1. **Discounts** — a quote applies exactly one active promotion: percentage off, a
   flat amount off, buy-one-get-one, or none. Business rule: never more than one at a
   time.
2. **Add-ons** — a quote may include any combination of gift wrap, extended warranty,
   and insurance: zero, one, two, or all three, and the combination changes per order.

## Decision
Discounts are a **Strategy** (`DiscountStrategy` interface; `PercentageDiscountStrategy`
/ `FlatAmountDiscountStrategy` / `BogoDiscountStrategy` / `NoDiscountStrategy`, exactly
one resolved and invoked per quote). Add-ons are a **Decorator** (`PriceComponent`
interface; `GiftWrapDecorator` / `ExtendedWarrantyDecorator` / `InsuranceDecorator`,
0..N wrapped around `BasePriceComponent`, each layer unaware of the others).

## Why this way round, concretely — what breaks if you swap them

### If add-ons were modeled as a Strategy
Strategy means "pick exactly one implementation of this interface." If add-ons were
`AddOnStrategy` implementations selected the same way discounts are, the API could only
accept **one** selection:

```java
// Broken: can express gift wrap OR insurance, never both.
public interface AddOnStrategy {
    BigDecimal applyAddOn(BigDecimal price);
}

AddOnStrategy addOn = resolveAddOnStrategy(request.addOnType()); // exactly one
BigDecimal priced = addOn.applyAddOn(afterDiscount);
```

A real order combining gift wrap *and* insurance either can't be expressed, or forces
an awkward workaround — a `CompositeAddOnStrategy` that internally loops over multiple
add-ons and applies each in turn. At that point you've just re-implemented Decorator
badly, inside a class whose name and interface still say "pick one."

### If discounts were modeled as Decorators
Decorator means "stack 0..N independent layers." If discount rules were decorators
instead of a Strategy selection, nothing would stop composing two that are supposed to
be mutually exclusive:

```java
// Broken: nothing prevents combining two discounts the business says are exclusive —
// and the result silently depends on wrap order, which was never a meaningful choice.
PriceComponent priced = new PercentageDiscountDecorator(
        new FlatAmountDiscountDecorator(new BasePriceComponent(subtotal), flatAmount),
        percentageOff);
// vs the other wrap order:
PriceComponent pricedOtherOrder = new FlatAmountDiscountDecorator(
        new PercentageDiscountDecorator(new BasePriceComponent(subtotal), percentageOff),
        flatAmount);
// priced.getPrice() != pricedOtherOrder.getPrice() — a $10 flat discount then 10% off
// is not the same number as 10% off then $10 flat off. The business never intended
// there to be an "order" here at all, because it never intended both to apply.
```

Nothing in the Decorator pattern itself enforces "only one of these layers may be
present" — that constraint has to be bolted on from outside (validation rejecting
multiple discount layers), which is exactly what `DiscountType` + a single resolved
`DiscountStrategy` gives you for free by construction.

## Consequences
- Adding a fourth discount rule means one new `DiscountStrategy` implementation and one
  new `DiscountType` enum value — the "exactly one, mutually exclusive" guarantee holds
  automatically, it's structural, not something a test has to keep re-verifying.
- Adding a fourth add-on means one new `PriceComponent` decorator — it composes with
  the existing two (and any future ones) with zero changes to them, proven by
  `PriceComponentDecoratorTest` stacking all three and asserting the combined total,
  and separately asserting stacking order doesn't change the result for these
  (commutative, additive) fees specifically.
- `PricingServiceTest` exercises the two concepts together (a discount **and** two
  stacked add-ons in one quote) to prove they compose cleanly *because* neither
  implementation knows the other pattern exists.

## Alternatives rejected
- **A single "PricingRule" abstraction covering both discounts and add-ons**: rejected
  — it would need internal branching ("if mutually-exclusive-type, do Strategy
  semantics; if stackable-type, do Decorator semantics"), which is strictly more
  complex than just using the two distinct, well-understood patterns whose semantics
  already match each concept exactly.

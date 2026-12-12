package dev.kairo.ir;

import dev.kairo.core.Diagnostic;
import java.util.HashSet;
import java.util.Set;

/**
 * Validates structural invariants on NodeIR (duplicate IDs, missing keys on List, binding grammar, slots).
 */
public final class IRValidator {
    private final BindingExpressionValidator expressionValidator = new BindingExpressionValidator();

    public Diagnostic.Bag validate(NodeIR root) {
        Diagnostic.Bag bag = new Diagnostic.Bag();
        validateInto(root, bag);
        return bag;
    }

    public void validateInto(NodeIR root, Diagnostic.Bag bag) {
        Set<String> seenIds = new HashSet<>();
        validateNode(root, seenIds, bag);
    }

    public void validateInto(IRDocument document, Diagnostic.Bag bag) {
        if (document.root() != null) {
            validateInto(document.root(), bag);
        }
        for (ComponentDefinition def : document.componentDefinitions().values()) {
            if (def.templateRoot() != null) {
                validateInto(def.templateRoot(), bag);
            }
        }
    }

    private void validateNode(NodeIR node, Set<String> seenIds, Diagnostic.Bag bag) {
        if (node.componentType() == null || node.componentType().isBlank()) {
            bag.error("IR_EMPTY_TYPE", "Component type cannot be blank", node.sourceLocation());
        }
        if (node.logicalId() != null && !node.logicalId().isBlank()) {
            if (!seenIds.add(node.logicalId())) {
                bag.error("IR_DUPLICATE_ID", "Duplicate logical id '" + node.logicalId() + "'", node.sourceLocation());
            }
        }
        if ("List".equals(node.componentType()) && (node.stableKeyExpr() == null || node.stableKeyExpr().isBlank())) {
            bag.error("IR_LIST_MISSING_KEY", "<List> requires a stable key attribute", node.sourceLocation());
        }
        if ("Item".equals(node.componentType()) && (node.stableKeyExpr() == null || node.stableKeyExpr().isBlank())) {
            bag.error("IR_ITEM_MISSING_KEY", "<Item> requires a stable 'key' attribute", node.sourceLocation());
        }
        if ("slot".equalsIgnoreCase(node.componentType()) && node.slotName() != null && node.slotName().isBlank()) {
            bag.error("IR_SLOT_MISSING_NAME", "<slot> 'name' attribute cannot be blank", node.sourceLocation());
        }
        String forProp = node.properties().get("for");
        if (forProp != null && !node.bindings().containsKey("for")) {
            expressionValidator.validate(forProp, node.sourceLocation(), bag);
        }
        for (BindingSpec binding : node.bindings().values()) {
            expressionValidator.validate(binding.expression(), node.sourceLocation(), bag);
        }
        for (String eventExpr : node.eventHandlers().values()) {
            if (eventExpr != null && !eventExpr.isBlank()) {
                expressionValidator.validate(eventExpr, node.sourceLocation(), bag);
            }
        }
        for (NodeIR child : node.children()) {
            validateNode(child, seenIds, bag);
        }
    }
}

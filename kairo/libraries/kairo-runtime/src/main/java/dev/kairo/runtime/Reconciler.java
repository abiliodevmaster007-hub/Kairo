package dev.kairo.runtime;

import dev.kairo.core.KairoId;
import dev.kairo.core.StableKey;
import dev.kairo.renderer.api.RenderPatch;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Keyed and unkeyed VirtualNode tree reconciler producing minimal ordered RenderPatches
 * using O(1) StableKey and logicalId indexing, O(n log n) LIS move minimization,
 * and block-indexed working order for scalable 10,000+ child diffs.
 */
public final class Reconciler {
    public List<RenderPatch> diff(VirtualNode prev, VirtualNode next) {
        if (prev == next) {
            return List.of();
        }
        List<RenderPatch> patches = new ArrayList<>();
        if (prev == null) {
            emitMountSubtree(next, patches);
            return patches;
        }
        if (next == null) {
            patches.add(new RenderPatch.RemoveNode(prev.id()));
            return patches;
        }
        if (!Objects.equals(prev.id(), next.id()) || !prev.componentType().equals(next.componentType())) {
            patches.add(new RenderPatch.RemoveNode(prev.id()));
            emitMountSubtree(next, patches);
            return patches;
        }
        reconcileNode(prev, next, patches);
        return patches;
    }

    private void emitMountSubtree(VirtualNode node, List<RenderPatch> patches) {
        patches.add(new RenderPatch.CreateNode(node.id(), node.componentType(), node.props(), node.style()));
        if (!node.visualStates().isEmpty()) {
            patches.add(new RenderPatch.UpdateVisualStates(node.id(), node.visualStates()));
        }
        patches.add(new RenderPatch.UpdateBounds(node.id(), node.bounds()));
        for (int i = 0; i < node.children().size(); i++) {
            VirtualNode child = node.children().get(i);
            emitMountSubtree(child, patches);
            patches.add(new RenderPatch.InsertChild(node.id(), child.id(), i));
        }
    }

    private void reconcileNode(VirtualNode prev, VirtualNode next, List<RenderPatch> patches) {
        if (prev == next) {
            return;
        }
        Map<String, String> prevProps = prev.props();
        Map<String, String> nextProps = next.props();
        if (prevProps != nextProps) {
            if (!nextProps.isEmpty()) {
                for (Map.Entry<String, String> entry : nextProps.entrySet()) {
                    String prevVal = prevProps.get(entry.getKey());
                    if (!Objects.equals(prevVal, entry.getValue())) {
                        patches.add(new RenderPatch.UpdateProp(next.id(), entry.getKey(), entry.getValue()));
                    }
                }
            }
            if (!prevProps.isEmpty()) {
                for (String prevKey : prevProps.keySet()) {
                    if ((!prevKey.startsWith("__") || "__hasClick".equals(prevKey)) && !nextProps.containsKey(prevKey)) {
                        patches.add(new RenderPatch.UpdateProp(next.id(), prevKey, null));
                    }
                }
            }
        }
        if (!Objects.equals(prev.style(), next.style())) {
            patches.add(new RenderPatch.UpdateStyle(next.id(), next.style()));
        }
        if (!Objects.equals(prev.visualStates(), next.visualStates())) {
            patches.add(new RenderPatch.UpdateVisualStates(next.id(), next.visualStates()));
        }
        if (!Objects.equals(prev.bounds(), next.bounds())) {
            patches.add(new RenderPatch.UpdateBounds(next.id(), next.bounds()));
        }

        List<VirtualNode> prevChildren = prev.children();
        List<VirtualNode> nextChildren = next.children();
        if (!prevChildren.isEmpty() || !nextChildren.isEmpty()) {
            reconcileChildren(next.id(), prevChildren, nextChildren, patches);
        }
    }

    private void reconcileChildren(
            KairoId parentId,
            List<VirtualNode> prevChildren,
            List<VirtualNode> nextChildren,
            List<RenderPatch> patches) {
        if (prevChildren.isEmpty()) {
            for (int i = 0; i < nextChildren.size(); i++) {
                VirtualNode nextChild = nextChildren.get(i);
                emitMountSubtree(nextChild, patches);
                patches.add(new RenderPatch.InsertChild(parentId, nextChild.id(), i));
            }
            return;
        }
        if (nextChildren.isEmpty()) {
            for (int i = prevChildren.size() - 1; i >= 0; i--) {
                patches.add(new RenderPatch.RemoveNode(prevChildren.get(i).id()));
            }
            return;
        }
        int childCount = nextChildren.size();
        if (prevChildren.size() == childCount && allMatchInPlace(prevChildren, nextChildren)) {
            for (int i = 0; i < childCount; i++) {
                reconcileNode(prevChildren.get(i), nextChildren.get(i), patches);
            }
            return;
        }

        Map<StableKey, Object> prevByKey = new HashMap<>(prevChildren.size() * 2);
        Map<String, Object> prevByLogicalId = new HashMap<>(prevChildren.size() * 2);
        for (VirtualNode prevChild : prevChildren) {
            if (prevChild.stableKey() != null) {
                indexCandidate(prevByKey, prevChild.stableKey(), prevChild);
            } else if (prevChild.logicalId() != null) {
                indexCandidate(prevByLogicalId, prevChild.logicalId(), prevChild);
            }
        }

        Set<VirtualNode> matchedPrevSet = Collections.newSetFromMap(new IdentityHashMap<>(nextChildren.size() * 2));
        List<VirtualNode> matchedPrevForNext = new ArrayList<>(nextChildren.size());

        // Pass 1: O(1) key/logicalId matching + positional fallback
        for (int nextIdx = 0; nextIdx < nextChildren.size(); nextIdx++) {
            VirtualNode nextChild = nextChildren.get(nextIdx);
            VirtualNode match = findMatchingPrev(nextChild, nextIdx, prevChildren, prevByKey, prevByLogicalId, matchedPrevSet);
            if (match != null) {
                matchedPrevSet.add(match);
            }
            matchedPrevForNext.add(match);
        }

        // Pass 2: Remove unmatched previous children in reverse order and collect survivors in prev order
        for (int i = prevChildren.size() - 1; i >= 0; i--) {
            VirtualNode prevChild = prevChildren.get(i);
            if (!matchedPrevSet.contains(prevChild)) {
                patches.add(new RenderPatch.RemoveNode(prevChild.id()));
            }
        }

        List<VirtualNode> survivors = new ArrayList<>(matchedPrevSet.size());
        Map<KairoId, Integer> survivorIndexById = new HashMap<>(Math.max(16, matchedPrevSet.size() * 2));
        for (VirtualNode prevChild : prevChildren) {
            if (matchedPrevSet.contains(prevChild)) {
                survivorIndexById.put(prevChild.id(), survivors.size());
                survivors.add(prevChild);
            }
        }

        if (survivors.isEmpty()) {
            for (int i = 0; i < nextChildren.size(); i++) {
                VirtualNode nextChild = nextChildren.get(i);
                emitMountSubtree(nextChild, patches);
                patches.add(new RenderPatch.InsertChild(parentId, nextChild.id(), i));
            }
            return;
        }

        // Compute Longest Increasing Subsequence over surviving prev positions to minimize MoveChild patches
        int nextCount = nextChildren.size();
        int[] nextSurvivorIndex = new int[nextCount];
        for (int i = 0; i < nextCount; i++) {
            VirtualNode matchedPrev = matchedPrevForNext.get(i);
            nextSurvivorIndex[i] = matchedPrev != null ? survivorIndexById.get(matchedPrev.id()) : -1;
        }
        boolean[] inLis = computeLisMask(nextSurvivorIndex);

        // Pass 3a: Backward reorder/insert pass using block-indexed sequence (sublinear moves & minimal MoveChild)
        IndexedBlockList working = new IndexedBlockList(survivors);
        VirtualNode anchor = null;
        for (int i = nextCount - 1; i >= 0; i--) {
            VirtualNode nextChild = nextChildren.get(i);
            VirtualNode matchedPrev = matchedPrevForNext.get(i);
            if (matchedPrev == null) {
                int insertIdx = anchor == null ? working.size() : working.indexOf(anchor.id());
                emitMountSubtree(nextChild, patches);
                patches.add(new RenderPatch.InsertChild(parentId, nextChild.id(), insertIdx));
                working.insertAt(insertIdx, nextChild);
            } else if (!inLis[i]) {
                int curIdx = working.indexOf(matchedPrev.id());
                int toIdx;
                if (anchor == null) {
                    toIdx = working.size() - 1;
                } else {
                    int anchorIdx = working.indexOf(anchor.id());
                    toIdx = curIdx < anchorIdx ? anchorIdx - 1 : anchorIdx;
                }
                if (curIdx != toIdx && curIdx >= 0) {
                    patches.add(new RenderPatch.MoveChild(parentId, matchedPrev.id(), curIdx, toIdx));
                    working.move(curIdx, toIdx);
                }
            }
            anchor = nextChild;
        }

        // Pass 3b: Deterministic forward prop/style/bounds & child subtree reconciliation
        for (int i = 0; i < nextCount; i++) {
            VirtualNode matchedPrev = matchedPrevForNext.get(i);
            if (matchedPrev != null) {
                reconcileNode(matchedPrev, nextChildren.get(i), patches);
            }
        }
    }

    private static boolean[] computeLisMask(int[] survivorPositions) {
        int n = survivorPositions.length;
        boolean[] inLis = new boolean[n];
        int[] tails = new int[n];
        int[] tailNextIndex = new int[n];
        int[] prevNextIndex = new int[n];
        Arrays.fill(prevNextIndex, -1);

        int len = 0;
        for (int i = 0; i < n; i++) {
            int val = survivorPositions[i];
            if (val < 0) {
                continue;
            }
            int pos = Arrays.binarySearch(tails, 0, len, val);
            if (pos < 0) {
                pos = -(pos + 1);
            }
            tails[pos] = val;
            tailNextIndex[pos] = i;
            if (pos > 0) {
                prevNextIndex[i] = tailNextIndex[pos - 1];
            }
            if (pos == len) {
                len++;
            }
        }

        if (len > 0) {
            int cur = tailNextIndex[len - 1];
            while (cur != -1) {
                inLis[cur] = true;
                cur = prevNextIndex[cur];
            }
        }
        return inLis;
    }

    private static final class IndexedBlockList {
        private static final int BLOCK_SIZE = 128;
        private static final int SPLIT_THRESHOLD = 256;

        private static final class Block {
            final List<VirtualNode> items = new ArrayList<>(SPLIT_THRESHOLD);
        }

        private final List<Block> blocks = new ArrayList<>();
        private final Map<KairoId, Block> blockById;
        private int totalSize;

        IndexedBlockList(List<VirtualNode> initial) {
            this.blockById = new HashMap<>(Math.max(16, initial.size() * 2));
            Block current = null;
            for (VirtualNode node : initial) {
                if (current == null || current.items.size() >= BLOCK_SIZE) {
                    current = new Block();
                    blocks.add(current);
                }
                current.items.add(node);
                blockById.put(node.id(), current);
                totalSize++;
            }
        }

        int size() {
            return totalSize;
        }

        int indexOf(KairoId id) {
            Block target = blockById.get(id);
            if (target == null) {
                return -1;
            }
            int offset = 0;
            for (Block block : blocks) {
                if (block == target) {
                    List<VirtualNode> items = block.items;
                    for (int j = 0; j < items.size(); j++) {
                        if (Objects.equals(items.get(j).id(), id)) {
                            return offset + j;
                        }
                    }
                    return -1;
                }
                offset += block.items.size();
            }
            return -1;
        }

        void insertAt(int index, VirtualNode node) {
            if (blocks.isEmpty()) {
                Block block = new Block();
                block.items.add(node);
                blocks.add(block);
                blockById.put(node.id(), block);
                totalSize = 1;
                return;
            }
            int clamped = Math.max(0, Math.min(index, totalSize));
            if (clamped == totalSize) {
                Block last = blocks.get(blocks.size() - 1);
                last.items.add(node);
                blockById.put(node.id(), last);
                totalSize++;
                maybeSplit(blocks.size() - 1, last);
                return;
            }
            int offset = 0;
            for (int bIdx = 0; bIdx < blocks.size(); bIdx++) {
                Block block = blocks.get(bIdx);
                int blockLen = block.items.size();
                if (clamped <= offset + blockLen) {
                    int localIdx = clamped - offset;
                    block.items.add(localIdx, node);
                    blockById.put(node.id(), block);
                    totalSize++;
                    maybeSplit(bIdx, block);
                    return;
                }
                offset += blockLen;
            }
        }

        void move(int fromIndex, int toIndex) {
            if (fromIndex == toIndex) {
                return;
            }
            VirtualNode moved = removeAt(fromIndex);
            if (moved != null) {
                insertAt(toIndex, moved);
            }
        }

        private VirtualNode removeAt(int index) {
            int offset = 0;
            for (int bIdx = 0; bIdx < blocks.size(); bIdx++) {
                Block block = blocks.get(bIdx);
                int blockLen = block.items.size();
                if (index < offset + blockLen) {
                    VirtualNode removed = block.items.remove(index - offset);
                    blockById.remove(removed.id());
                    totalSize--;
                    if (block.items.isEmpty()) {
                        blocks.remove(bIdx);
                    }
                    return removed;
                }
                offset += blockLen;
            }
            return null;
        }

        private void maybeSplit(int blockIdx, Block block) {
            if (block.items.size() <= SPLIT_THRESHOLD) {
                return;
            }
            Block right = new Block();
            int splitPoint = BLOCK_SIZE;
            List<VirtualNode> tail = block.items.subList(splitPoint, block.items.size());
            right.items.addAll(tail);
            tail.clear();
            for (VirtualNode movedNode : right.items) {
                blockById.put(movedNode.id(), right);
            }
            blocks.add(blockIdx + 1, right);
        }
    }

    @SuppressWarnings("unchecked")
    private static <K> void indexCandidate(Map<K, Object> index, K key, VirtualNode node) {
        Object existing = index.get(key);
        if (existing == null) {
            index.put(key, node);
        } else if (existing instanceof VirtualNode first) {
            Deque<VirtualNode> queue = new ArrayDeque<>(4);
            queue.addLast(first);
            queue.addLast(node);
            index.put(key, queue);
        } else {
            ((Deque<VirtualNode>) existing).addLast(node);
        }
    }

    @SuppressWarnings("unchecked")
    private static <K> VirtualNode pollCandidate(
            Map<K, Object> index,
            K key,
            String componentType,
            Set<VirtualNode> alreadyMatched) {
        Object entry = index.get(key);
        if (entry == null) {
            return null;
        }
        if (entry instanceof VirtualNode single) {
            if (!alreadyMatched.contains(single) && componentType.equals(single.componentType())) {
                index.remove(key);
                return single;
            }
            return null;
        }
        Deque<VirtualNode> queue = (Deque<VirtualNode>) entry;
        int checked = 0;
        int size = queue.size();
        while (checked < size) {
            VirtualNode candidate = queue.pollFirst();
            checked++;
            if (candidate == null) break;
            if (!alreadyMatched.contains(candidate) && componentType.equals(candidate.componentType())) {
                if (queue.isEmpty()) {
                    index.remove(key);
                }
                return candidate;
            }
            queue.addLast(candidate);
        }
        return null;
    }

    private VirtualNode findMatchingPrev(
            VirtualNode nextChild,
            int nextIdx,
            List<VirtualNode> prevChildren,
            Map<StableKey, Object> prevByKey,
            Map<String, Object> prevByLogicalId,
            Set<VirtualNode> alreadyMatched) {
        if (nextChild.stableKey() != null) {
            return pollCandidate(prevByKey, nextChild.stableKey(), nextChild.componentType(), alreadyMatched);
        }
        if (nextChild.logicalId() != null) {
            return pollCandidate(prevByLogicalId, nextChild.logicalId(), nextChild.componentType(), alreadyMatched);
        }
        if (nextIdx < prevChildren.size()) {
            VirtualNode positional = prevChildren.get(nextIdx);
            if (!alreadyMatched.contains(positional)
                    && positional.stableKey() == null
                    && positional.logicalId() == null
                    && positional.componentType().equals(nextChild.componentType())) {
                return positional;
            }
        }
        return null;
    }

    private static boolean allMatchInPlace(List<VirtualNode> prevChildren, List<VirtualNode> nextChildren) {
        int count = prevChildren.size();
        for (int i = 0; i < count; i++) {
            if (!matchesInPlace(prevChildren.get(i), nextChildren.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchesInPlace(VirtualNode prev, VirtualNode next) {
        if (prev == next) {
            return true;
        }
        if (!prev.componentType().equals(next.componentType())) {
            return false;
        }
        StableKey nextKey = next.stableKey();
        if (nextKey != null) {
            return nextKey.equals(prev.stableKey());
        }
        if (prev.stableKey() != null) {
            return false;
        }
        return Objects.equals(prev.logicalId(), next.logicalId());
    }
}

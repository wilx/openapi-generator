package org.openapitools.codegen.validations.oas;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.openapitools.codegen.validations.oas.OneOfOverlapValidator.Site;

/** Bounded evidence shared by all collectively covered alternatives in one warning. */
final class OneOfPartitions {
    private static final int MAX_DETAIL_CHARS = 800;
    private final Map<Integer, Group> groups = new LinkedHashMap<>();
    private int total;
    private int shown;
    private int remainingChars = MAX_DETAIL_CHARS;

    private static final class Group {
        private final BitSet covering = new BitSet();
        private final List<String> examples = new ArrayList<>();
    }

    void record(int source, Map<String, JsonNode> conditions, int target) {
        total++;
        Group group = groups.get(source);
        if (group == null) {
            if (groups.size() >= Site.MAX_DETAILS || shown >= Site.MAX_DETAILS) {
                return;
            }
            group = new Group();
            groups.put(source, group);
        }
        group.covering.set(target);
        if (shown >= Site.MAX_DETAILS) {
            return;
        }

        // Omit an entire partition if a shortened condition would suggest
        // coverage of more values than the proof actually checked.
        StringBuilder detail = new StringBuilder();
        for (Map.Entry<String, JsonNode> entry : conditions.entrySet()) {
            String path = entry.getKey();
            JsonNode value = entry.getValue();
            if (path.length() > remainingChars - detail.length() || path.chars().anyMatch(Character::isISOControl)
                    || Site.abbreviated(value)) {
                return;
            }
            if (detail.length() > 0) {
                detail.append(" and ");
            }
            detail.append(path).append(" = ").append(value.isMissingNode() ? "absent" : value.toString());
        }
        detail.append(" implies ").append(target);
        if (detail.length() <= remainingChars) {
            remainingChars -= detail.length();
            group.examples.add(detail.toString());
            shown++;
        }
    }

    boolean isEmpty() {
        return total == 0;
    }

    String explanation() {
        List<String> reasons = new ArrayList<>();
        groups.forEach((source, group) -> {
            List<Integer> indices = group.covering.stream().limit(Site.MAX_DETAILS).boxed().collect(Collectors.toList());
            String more = group.covering.cardinality() > indices.size() ? " and others" : "";
            String details = group.examples.isEmpty() ? "" : " (" + String.join(", ", group.examples) + ")";
            reasons.add(source + " covered by " + indices + more + details);
        });
        if (shown < total) {
            reasons.add(shown + " of " + total + " partitions shown");
        }
        return String.join(", ", reasons);
    }
}

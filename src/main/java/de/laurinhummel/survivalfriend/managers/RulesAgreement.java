package de.laurinhummel.survivalfriend.managers;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Tracks consent to the ordered rule texts, independently of their menu layout. */
public final class RulesAgreement {
    public record Category(String title, List<String> rules) {
        public Category {
            rules = rules.stream().map(String::trim).filter(rule -> !rule.isEmpty()).toList();
        }
    }

    private final List<Category> categories;
    private final String revision;
    private final Map<UUID, String> accepted = new HashMap<>();

    public RulesAgreement(List<Category> categories) {
        this.categories = categories.stream().filter(category -> !category.rules().isEmpty()).toList();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            // Match the revisions already stored for the legacy flat list.
            for (Category category : this.categories) {
                for (String rule : category.rules()) {
                    byte[] bytes = rule.getBytes(StandardCharsets.UTF_8);
                    digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
                    digest.update(bytes);
                }
            }
            revision = HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    public List<Category> getCategories() { return categories; }
    public String getRevision() { return revision; }
    public synchronized boolean hasAccepted(UUID player) { return revision.equals(accepted.get(player)); }
    public synchronized void restore(UUID player, String revision) { accepted.put(player, revision); }
}

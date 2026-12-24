package com.claimsaathi.policy;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Finds the clauses of one policy that a question is about. */
@Service
public class PolicyIndex {
    /** A clause with its vector, ready to be stored. */
    public record Entry(Clause clause, String embedding) {
    }

    /** similarity is at most 1. exact means the clause contains every word that was searched. */
    public record Match(int page, String section, String heading, String text, double similarity, boolean exact) {
        /**
         * Below this, a clause may be about something else. Only a hint: in SearchQualityTest it flags
         * 7 of 8 questions the unseen policy does not answer, but also 6 of 32 that it does.
         */
        private static final double CLEAR = 0.36;

        public boolean clear() {
            return exact || similarity >= CLEAR;
        }
    }

    /**
     * By meaning, except that clauses with all the words come first, for terms such as "TPA". Merging
     * a full word ranking into this gave worse results in SearchQualityTest: everyday words such as
     * "pay" pulled up the wrong clauses.
     */
    private static final String SEARCH = """
            SELECT c.page, c.section, c.heading, c.content AS text, 1 - (c.embedding <=> CAST(:vector AS vector)) AS similarity,
                   c.words @@ plainto_tsquery('english', :question) AS exact
            FROM policy_clauses c JOIN documents d ON d.id = c.document_id
            WHERE d.case_id = :case AND d.type = 'POLICY'
            ORDER BY exact DESC, similarity DESC, c.id
            LIMIT :limit""";

    private final JdbcClient jdbc;
    private final Embedder embedder;

    PolicyIndex(JdbcClient jdbc, Embedder embedder) {
        this.jdbc = jdbc;
        this.embedder = embedder;
    }

    /** The slow part, kept apart from storing so that it can run outside a transaction. */
    public List<Entry> prepare(List<String> pages) {
        return ClauseSplitter.split(pages).stream()
                .map(c -> new Entry(c, vector(c.heading().isEmpty() ? c.text() : c.heading() + ". " + c.text()))).toList();
    }

    public void replace(UUID documentId, List<Entry> entries) {
        jdbc.sql("DELETE FROM policy_clauses WHERE document_id = ?").param(documentId).update();
        for (Entry entry : entries) {
            Clause c = entry.clause();
            jdbc.sql("INSERT INTO policy_clauses (document_id, page, section, heading, content, embedding) VALUES (?, ?, ?, ?, ?, CAST(? AS vector))")
                    .params(Arrays.asList(documentId, c.page(), c.section(), c.heading(), c.text(), entry.embedding())).update();
        }
    }

    public List<Match> search(UUID caseId, String question, int limit) {
        return jdbc.sql(SEARCH).param("case", caseId).param("vector", vector(question)).param("question", question)
                .param("limit", limit).query(Match.class).list();
    }

    private String vector(String text) {
        return Arrays.toString(embedder.embed(text));
    }
}

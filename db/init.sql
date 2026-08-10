-- LexSearch schema. Owned by this file, Spring AI does not initialize anything
-- (spring.ai.vectorstore.pgvector.initialize-schema=false).
--
-- One table carries both retrieval paths: the tsvector column feeds the keyword
-- search, the vector column feeds the semantic search. Same rows, same ids,
-- so Reciprocal Rank Fusion can merge two rankings over identical documents.

CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS vector_store (
    id        uuid PRIMARY KEY,
    content   text NOT NULL,
    metadata  jsonb NOT NULL DEFAULT '{}'::jsonb,
    embedding vector(768),
    -- Generated, so the keyword index can never drift from the content.
    tsv       tsvector GENERATED ALWAYS AS (to_tsvector('german', content)) STORED
);

CREATE INDEX IF NOT EXISTS vector_store_tsv_idx
    ON vector_store USING gin (tsv);

CREATE INDEX IF NOT EXISTS vector_store_embedding_idx
    ON vector_store USING hnsw (embedding vector_cosine_ops);

-- The language neutral article label is the stable identity of a chunk and the
-- join key for the evaluation goldset.
CREATE UNIQUE INDEX IF NOT EXISTS vector_store_label_idx
    ON vector_store ((metadata ->> 'label'));

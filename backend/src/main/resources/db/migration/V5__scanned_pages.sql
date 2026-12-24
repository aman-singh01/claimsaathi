-- Only for pages read from an image: the page's rotation, and each word with its place on the page
ALTER TABLE document_pages ADD COLUMN scan jsonb;

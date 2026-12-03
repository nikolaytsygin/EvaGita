-- Additive rich-text document; existing plain descriptions stay unchanged.
ALTER TABLE tasks ADD COLUMN description_document TEXT;

-- Execute uma vez em cada banco chat existente, como administrador.
-- O índice não altera o conteúdo das mensagens; UUIDs duplicados impedem a migração.
ALTER TABLE mensagens
    ADD COLUMN mensagem_uuid CHAR(36) CHARACTER SET ascii COLLATE ascii_bin
        GENERATED ALWAYS AS (CASE WHEN JSON_VALID(conteudo)
            THEN JSON_UNQUOTE(JSON_EXTRACT(conteudo, '$.id')) ELSE NULL END) STORED,
    ADD UNIQUE KEY uq_mensagem_uuid (mensagem_uuid);

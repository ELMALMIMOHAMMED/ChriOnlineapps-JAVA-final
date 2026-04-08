-- =============================================================================
-- ChriOnline — Fiches produit : vendeur soumet, administrateur approuve / refuse.
-- À exécuter UNE FOIS sur une base existante (après chrionline_schema_all.sql).
-- MySQL / MariaDB, utf8mb4.
-- =============================================================================

USE chrionline;

-- Colonne de workflow + vendeur + métadonnées de modération
ALTER TABLE products
    ADD COLUMN listing_status VARCHAR(20) NOT NULL DEFAULT 'APPROVED'
        COMMENT 'PENDING = en attente, APPROVED = visible catalogue, REJECTED = refusé'
        AFTER source_catalogue;

ALTER TABLE products
    ADD COLUMN seller_id INT NULL COMMENT 'id_user du vendeur (soumission)' AFTER listing_status,
    ADD CONSTRAINT fk_products_seller FOREIGN KEY (seller_id) REFERENCES `user` (id_user);

ALTER TABLE products
    ADD COLUMN submitted_at DATETIME NULL COMMENT 'Date de soumission vendeur' AFTER seller_id,
    ADD COLUMN reviewed_at DATETIME NULL COMMENT 'Date de décision admin' AFTER submitted_at,
    ADD COLUMN reviewed_by_user_id INT NULL COMMENT 'Administrateur ayant validé/refusé' AFTER reviewed_at,
    ADD COLUMN rejection_reason VARCHAR(512) NULL AFTER reviewed_by_user_id,
    ADD CONSTRAINT fk_products_reviewer FOREIGN KEY (reviewed_by_user_id) REFERENCES `user` (id_user);

-- Catalogue historique : tout est déjà publié (avant ce workflow, tout venait de l’admin / seed).
UPDATE products SET listing_status = 'APPROVED' WHERE seller_id IS NULL;

-- Nouveaux produits : identifiant auto-généré (les anciennes lignes gardent leur product_id).
ALTER TABLE products MODIFY COLUMN product_id INT NOT NULL AUTO_INCREMENT;

CREATE INDEX idx_products_listing_status ON products (listing_status);
CREATE INDEX idx_products_seller_id ON products (seller_id);

-- =============================================================================
-- Rôles (table `user`) : CLIENT (défaut), SELLER (vendeur), ADMIN (modération).
-- Exemples ci-dessous — adaptez les id_user à votre base.
-- =============================================================================
-- UPDATE `user` SET role = 'SELLER' WHERE id_user = 2;
-- UPDATE `user` SET role = 'ADMIN' WHERE id_user = 1;

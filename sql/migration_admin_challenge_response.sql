-- Ajout support authentification admin RSA challenge-response
ALTER TABLE `user`
    ADD COLUMN admin_public_key_pem TEXT NULL COMMENT 'Clé publique PEM pour auth admin challenge-response';

-- Exemple d'assignation (remplacer ... par la vraie clé PEM)
-- UPDATE `user`
-- SET role='ADMIN', admin_public_key_pem='-----BEGIN PUBLIC KEY-----\n...\n-----END PUBLIC KEY-----'
-- WHERE email='admin@chrionline.local';

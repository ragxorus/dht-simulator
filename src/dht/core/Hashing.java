package dht.core;

/** Fonctions de hachage des clés et des nœuds. */
public final class Hashing {
    /** Nombre de bits de l'espace d'identifiants (2^m positions). Configurable via {@link #configure(int)}. */
    public static int M = 6;
    public static int RING_SIZE = 1 << M;

    private Hashing() {}

    /** Fixe la taille de l'anneau ; à appeler avant de créer le moindre nœud. */
    public static void configure(int bits) {
        if (bits < 1 || bits > 30) throw new IllegalArgumentException("ring_bits doit être entre 1 et 30");
        M = bits;
        RING_SIZE = 1 << bits;
    }

    /** Hache une clé texte en un identifiant de l'anneau (SHA-256 tronqué). */
    public static int hashKey(String key) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            int h = ((d[0] & 0xff) << 24) | ((d[1] & 0xff) << 16) | ((d[2] & 0xff) << 8) | (d[3] & 0xff);
            return Math.floorMod(h, RING_SIZE);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

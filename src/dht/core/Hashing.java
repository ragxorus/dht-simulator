package dht.core;

/** Fonctions de hachage des clés et des nœuds. */
public final class Hashing {
    /** Taille de l'espace d'identifiants : 2^m. m=6 -> 64 positions, idéal pour visualiser. */
    public static final int M = 6;
    public static final int RING_SIZE = 1 << M;

    private Hashing() {}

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

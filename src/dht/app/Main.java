package dht.app;

import dht.config.ConfigLoader;
import dht.config.SimulationConfig;
import dht.simulation.ScenarioRunner;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Point d'entrée : {@code java dht.app.Main [config.yaml]}.
 * Sans argument, lit {@code config.yaml} dans le répertoire courant.
 */
public class Main {
    public static void main(String[] args) throws Exception {
        Path path = Path.of(args.length > 0 ? args[0] : "config.yaml");
        if (!Files.exists(path)) {
            System.err.println("Fichier de configuration introuvable : " + path.toAbsolutePath());
            System.exit(1);
        }
        SimulationConfig cfg;
        try {
            cfg = ConfigLoader.load(path);
        } catch (IllegalArgumentException e) {
            System.err.println("Configuration invalide (" + path + ") : " + e.getMessage());
            System.exit(2);
            return;
        }
        new ScenarioRunner(cfg).run();
    }
}

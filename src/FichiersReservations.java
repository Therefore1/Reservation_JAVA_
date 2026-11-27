import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.OffsetDateTime;

public final class FichiersReservations {
    private static final Path JOURNAL = Path.of("logs.txt");
    private static final String BINAIRE = "reservations.dat";

    private interface Ecriture {
        void ecrire(Path fichier) throws IOException;
    }

    private FichiersReservations() {}

    public static synchronized void journaliser(String utilisateur, String operation, boolean succes, String resultat) {
        String ligne = OffsetDateTime.now() + "\t" + surUneLigne(utilisateur) + "\t" + surUneLigne(operation) + "\t"
                + (succes ? "SUCCÈS : " : "ÉCHEC : ") + surUneLigne(resultat) + System.lineSeparator();
        try (var canal = FileChannel.open(JOURNAL, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var verrou = canal.lock()) {
            canal.position(canal.size());
            var octets = StandardCharsets.UTF_8.encode(ligne);
            while (octets.hasRemaining()) canal.write(octets);
        } catch (IOException e) {
            System.err.println("Impossible d’écrire dans logs.txt : " + e.getMessage());
        }
    }

    public static Path exporterCsv(Path dossier, Reservation[] reservations) throws IOException {
        return ecrire(dossier.resolve("reservations.csv"), fichier -> {
            try (var sortie = Files.newBufferedWriter(fichier, StandardCharsets.UTF_8)) {
                sortie.write("id;idUtilisateur;idSalle;date;heureDebut;heureFin;motif;statut");
                sortie.newLine();
                for (Reservation reservation : reservations) {
                    sortie.write(reservation.id() + ";" + reservation.idUtilisateur() + ";" + reservation.idSalle() + ";"
                            + reservation.date() + ";" + reservation.heureDebut() + ";" + reservation.heureFin() + ";"
                            + celluleCsv(reservation.motif()) + ";" + celluleCsv(reservation.statut()));
                    sortie.newLine();
                }
            }
        });
    }

    public static Path sauvegarder(Path dossier, Reservation[] reservations) throws IOException {
        return ecrire(dossier.resolve(BINAIRE), fichier -> {
            try (var sortie = new ObjectOutputStream(Files.newOutputStream(fichier))) {
                sortie.writeObject(reservations);
            }
        });
    }

    public static Reservation[] lire(Path dossier) throws IOException, ClassNotFoundException {
        Path fichier = dossier.resolve(BINAIRE);
        if (Files.notExists(fichier)) throw new IOException("Aucune sauvegarde binaire n’a été créée pour ce compte.");
        try (var entree = new ObjectInputStream(Files.newInputStream(fichier))) {
            entree.setObjectInputFilter(ObjectInputFilter.Config.createFilter(
                    "maxdepth=8;maxarray=100000;Reservation;java.time.Ser;java.time.LocalDate;java.time.LocalTime;!*"));
            if (entree.readObject() instanceof Reservation[] reservations) {
                for (Reservation reservation : reservations) {
                    if (reservation == null || reservation.date() == null || reservation.heureDebut() == null
                            || reservation.heureFin() == null || reservation.motif() == null || reservation.statut() == null) {
                        throw new IOException("La sauvegarde contient une réservation incomplète.");
                    }
                }
                return reservations;
            }
            throw new IOException("Ce fichier ne contient pas de réservations.");
        }
    }

    private static Path ecrire(Path fichier, Ecriture ecriture) throws IOException {
        Files.createDirectories(fichier.getParent());
        Path temporaire = Files.createTempFile(fichier.getParent(), "reservations-", ".tmp");
        try {
            ecriture.ecrire(temporaire);
            try {
                Files.move(temporaire, fichier, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporaire, fichier, StandardCopyOption.REPLACE_EXISTING);
            }
            return fichier.toAbsolutePath();
        } finally {
            Files.deleteIfExists(temporaire);
        }
    }

    private static String celluleCsv(String valeur) {
        String texte = valeur.stripLeading();
        if (!texte.isEmpty() && "=+-@".indexOf(texte.charAt(0)) >= 0) valeur = "'" + valeur;
        return "\"" + valeur.replace("\"", "\"\"") + "\"";
    }

    private static String surUneLigne(String texte) {
        return texte == null ? "" : texte.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
    }
}

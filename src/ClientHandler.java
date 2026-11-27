import java.io.EOFException;
import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public class ClientHandler implements Runnable {
    private final Socket socket;
    private final DatabaseConnection base;
    private final ReservationDAO reservations;

    private record Utilisateur(int id, String email, String role) {}

    public ClientHandler(Socket socket, DatabaseConnection base) {
        this.socket = socket;
        this.base = base;
        reservations = new ReservationDAO(base);
    }

    @Override
    public void run() {
        try (socket; var sortie = new ObjectOutputStream(socket.getOutputStream())) {
            sortie.flush();
            try (var entree = new ObjectInputStream(socket.getInputStream())) {
                entree.setObjectInputFilter(ObjectInputFilter.Config.createFilter(
                        "maxdepth=8;Request;Reservation;Salle;java.time.Ser;java.time.LocalDate;java.time.LocalTime;!*"));
                Utilisateur utilisateur = null;
                while (entree.readObject() instanceof Request demande) {
                    Response reponse;
                    try {
                        if (Request.AUTHENTIFIER.equals(demande.action())) {
                            utilisateur = null;
                            utilisateur = authentifier(demande.email(), demande.motDePasse());
                            reponse = utilisateur == null ? Response.message(false, "Identifiants incorrects.")
                                    : new Response(true, "Connexion réussie.", utilisateur.role(),
                                            new Salle[0], new Reservation[0]);
                        } else {
                            reponse = executer(demande, utilisateur);
                        }
                    } catch (ReservationDAO.SalleIndisponibleException e) {
                        reponse = Response.message(false, e.getMessage());
                    } catch (SQLException | GeneralSecurityException e) {
                        System.err.println("Erreur lors du traitement : " + e.getMessage());
                        reponse = Response.message(false, "Impossible d’effectuer cette opération.");
                    }
                    FichiersReservations.journaliser(utilisateur == null ? "Anonyme" : utilisateur.email(),
                            demande.action(), reponse.succes(), reponse.message());
                    sortie.reset();
                    sortie.writeObject(reponse);
                    sortie.flush();
                }
            }
        } catch (IOException | ClassNotFoundException e) {
            if (!(e instanceof EOFException)) {
                System.err.println("Connexion client interrompue : " + e.getMessage());
            }
        }
    }

    private Response executer(Request demande, Utilisateur utilisateur) throws SQLException {
        if (utilisateur == null) return Response.message(false, "Connectez-vous d’abord.");
        if (demande.action() == null) return Response.message(false, "Opération inconnue.");

        return switch (demande.action()) {
            case Request.SALLES -> new Response(true, "Salles chargées.", utilisateur.role(),
                    listerSalles(), new Reservation[0]);
            case Request.RESERVATIONS -> {
                List<Reservation> liste = "ADMIN".equals(utilisateur.role())
                        ? reservations.lister() : reservations.lister(utilisateur.id());
                yield new Response(true, "Réservations chargées.", utilisateur.role(),
                        new Salle[0], liste.toArray(Reservation[]::new));
            }
            case Request.AJOUTER, Request.MODIFIER -> enregistrer(demande, utilisateur.id());
            case Request.ANNULER -> reservations.annuler(demande.idReservation(), utilisateur.id())
                    ? Response.message(true, "Réservation annulée.")
                    : Response.message(false, "Réservation introuvable ou déjà annulée.");
            case Request.SUPPRIMER -> reservations.supprimer(demande.idReservation(), utilisateur.id())
                    ? Response.message(true, "Réservation supprimée.")
                    : Response.message(false, "Réservation introuvable.");
            case Request.AJOUTER_SALLE, Request.MODIFIER_SALLE, Request.SUPPRIMER_SALLE ->
                    "ADMIN".equals(utilisateur.role()) ? gererSalle(demande)
                            : Response.message(false, "Cette opération est réservée à l’administrateur.");
            default -> Response.message(false, "Opération inconnue.");
        };
    }

    private Response gererSalle(Request demande) throws SQLException {
        Salle salle = demande.salle();
        if (salle == null) return Response.message(false, "Sélectionnez une salle.");

        if (Request.SUPPRIMER_SALLE.equals(demande.action())) {
            try (var connexion = base.ouvrir();
                 var requete = connexion.prepareStatement("DELETE FROM Salle WHERE id = ?")) {
                requete.setInt(1, salle.id());
                return requete.executeUpdate() > 0 ? Response.message(true, "Salle supprimée.")
                        : Response.message(false, "Salle introuvable.");
            } catch (SQLException e) {
                if (e.getErrorCode() == 1451) return Response.message(false, "Cette salle est liée à des réservations.");
                throw e;
            }
        }

        if (salle.nom() == null || salle.nom().isBlank() || salle.nom().length() > 100
                || salle.type() == null || salle.type().isBlank() || salle.type().length() > 50
                || salle.capacite() <= 0) {
            return Response.message(false, "Indiquez un nom, un type et une capacité positive.");
        }
        boolean ajout = Request.AJOUTER_SALLE.equals(demande.action());
        String champs = "nom = ?, type = ?, capacite = ?, disponible = ?";
        String sql = ajout ? "INSERT INTO Salle SET " + champs : "UPDATE Salle SET " + champs + " WHERE id = ?";
        try (var connexion = base.ouvrir(); var requete = connexion.prepareStatement(sql)) {
            requete.setString(1, salle.nom());
            requete.setString(2, salle.type());
            requete.setInt(3, salle.capacite());
            requete.setBoolean(4, salle.disponible());
            if (!ajout) requete.setInt(5, salle.id());
            return requete.executeUpdate() > 0 ? Response.message(true, ajout ? "Salle ajoutée." : "Salle modifiée.")
                    : Response.message(false, "Salle introuvable.");
        }
    }

    private Response enregistrer(Request demande, int idUtilisateur) throws SQLException {
        Reservation saisie = demande.reservation();
        if (saisie == null || saisie.date() == null || saisie.heureDebut() == null || saisie.heureFin() == null
                || saisie.motif() == null || saisie.motif().isBlank() || saisie.motif().length() > 200
                || !saisie.heureDebut().isBefore(saisie.heureFin())) {
            return Response.message(false, "Indiquez un créneau valide et un motif de 200 caractères maximum.");
        }
        Reservation reservation = new Reservation(saisie.id(), idUtilisateur, saisie.idSalle(), saisie.date(),
                saisie.heureDebut(), saisie.heureFin(), saisie.motif(), "CONFIRMEE");
        if (Request.AJOUTER.equals(demande.action())) {
            int id = reservations.ajouter(reservation);
            return Response.message(true, "Réservation ajoutée (n° " + id + ").");
        }
        return reservations.modifierConfirmee(reservation)
                ? Response.message(true, "Réservation modifiée.")
                : Response.message(false, "Réservation introuvable ou déjà annulée.");
    }

    private Salle[] listerSalles() throws SQLException {
        List<Salle> salles = new ArrayList<>();
        try (var connexion = base.ouvrir();
             var requete = connexion.prepareStatement("SELECT * FROM Salle ORDER BY id");
             var resultat = requete.executeQuery()) {
            while (resultat.next()) {
                salles.add(new Salle(resultat.getInt("id"), resultat.getString("nom"), resultat.getString("type"),
                        resultat.getInt("capacite"), resultat.getBoolean("disponible")));
            }
        }
        return salles.toArray(Salle[]::new);
    }

    private Utilisateur authentifier(String email, String motDePasse) throws SQLException, GeneralSecurityException {
        if (email == null || motDePasse == null || email.isBlank() || motDePasse.isEmpty()) return null;
        try (var connexion = base.ouvrir();
             var requete = connexion.prepareStatement("SELECT id, email, motDePasse, role FROM Utilisateur WHERE email = ?")) {
            requete.setString(1, email.trim());
            try (var resultat = requete.executeQuery()) {
                if (resultat.next() && verifierMotDePasse(motDePasse, resultat.getString("motDePasse"))) {
                    return new Utilisateur(resultat.getInt("id"), resultat.getString("email"), resultat.getString("role"));
                }
                return null;
            }
        }
    }

    private boolean verifierMotDePasse(String motDePasse, String hachage) throws GeneralSecurityException {
        String[] parties = hachage.split("\\$", -1);
        if (parties.length != 3) return false;
        try {
            byte[] sel = Base64.getDecoder().decode(parties[1]);
            byte[] attendu = Base64.getDecoder().decode(parties[2]);
            var spec = new PBEKeySpec(motDePasse.toCharArray(), sel, Integer.parseInt(parties[0]), attendu.length * 8);
            try {
                byte[] derive = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
                return MessageDigest.isEqual(attendu, derive);
            } finally {
                spec.clearPassword();
            }
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}

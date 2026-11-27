import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

public class ReservationDAO {
    private static final String CHAMPS =
            "idUtilisateur = ?, idSalle = ?, date = ?, heureDebut = ?, heureFin = ?, motif = ?, statut = ?";
    private final DatabaseConnection base;

    static final class SalleIndisponibleException extends SQLException {
        SalleIndisponibleException() {
            super("Salle indisponible pour ce créneau.");
        }
    }

    public ReservationDAO(DatabaseConnection base) {
        this.base = base;
    }

    public int ajouter(Reservation reservation) throws SQLException {
        return enregistrer(reservation, true, false);
    }

    public List<Reservation> lister() throws SQLException {
        return lister(null);
    }

    public List<Reservation> lister(int idUtilisateur) throws SQLException {
        return lister(Integer.valueOf(idUtilisateur));
    }

    private List<Reservation> lister(Integer idUtilisateur) throws SQLException {
        String condition = idUtilisateur == null ? "" : " WHERE idUtilisateur = ?";
        String sql = "SELECT * FROM Reservation" + condition + " ORDER BY date, heureDebut, id";
        List<Reservation> reservations = new ArrayList<>();
        try (var connexion = base.ouvrir();
             var requete = connexion.prepareStatement(sql)) {
            if (idUtilisateur != null) requete.setInt(1, idUtilisateur);
            try (var resultat = requete.executeQuery()) {
                while (resultat.next()) {
                    reservations.add(new Reservation(resultat.getInt("id"), resultat.getInt("idUtilisateur"),
                            resultat.getInt("idSalle"), resultat.getObject("date", LocalDate.class),
                            resultat.getObject("heureDebut", LocalTime.class), resultat.getObject("heureFin", LocalTime.class),
                            resultat.getString("motif"), resultat.getString("statut")));
                }
            }
        }
        return reservations;
    }

    public boolean modifier(Reservation reservation) throws SQLException {
        return enregistrer(reservation, false, false) > 0;
    }

    public boolean modifierConfirmee(Reservation reservation) throws SQLException {
        return enregistrer(reservation, false, true) > 0;
    }

    private int enregistrer(Reservation reservation, boolean ajout, boolean verifierProprietaire) throws SQLException {
        String sql = ajout ? "INSERT INTO Reservation SET " + CHAMPS
                : "UPDATE Reservation SET " + CHAMPS + " WHERE id = ?";
        if (verifierProprietaire) sql += " AND idUtilisateur = ? AND statut = 'CONFIRMEE'";

        try (var connexion = base.ouvrir()) {
            connexion.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            connexion.setAutoCommit(false);
            try {
                verifierDisponibilite(connexion, reservation, ajout ? 0 : reservation.id());
                int resultat;
                try (var requete = connexion.prepareStatement(sql,
                        ajout ? Statement.RETURN_GENERATED_KEYS : Statement.NO_GENERATED_KEYS)) {
                    remplir(requete, reservation);
                    if (!ajout) requete.setInt(8, reservation.id());
                    if (verifierProprietaire) requete.setInt(9, reservation.idUtilisateur());
                    resultat = requete.executeUpdate();
                    if (ajout) {
                        try (var cles = requete.getGeneratedKeys()) {
                            if (!cles.next()) throw new SQLException("Identifiant de la réservation introuvable.");
                            resultat = cles.getInt(1);
                        }
                    }
                }
                connexion.commit();
                return resultat;
            } catch (SQLException e) {
                try {
                    connexion.rollback();
                } catch (SQLException eRollback) {
                    e.addSuppressed(eRollback);
                }
                throw e;
            }
        }
    }

    private void verifierDisponibilite(Connection connexion, Reservation reservation, int idExclu) throws SQLException {
        if ("ANNULEE".equals(reservation.statut())) return;

        try (var requete = connexion.prepareStatement("SELECT disponible FROM Salle WHERE id = ? FOR UPDATE")) {
            requete.setInt(1, reservation.idSalle());
            try (var resultat = requete.executeQuery()) {
                if (!resultat.next() || !resultat.getBoolean("disponible")) throw new SalleIndisponibleException();
            }
        }

        String sql = "SELECT 1 FROM Reservation WHERE idSalle = ? AND date = ? AND statut <> 'ANNULEE' "
                + "AND heureDebut < ? AND heureFin > ? AND id <> ? LIMIT 1";
        try (var requete = connexion.prepareStatement(sql)) {
            requete.setInt(1, reservation.idSalle());
            requete.setObject(2, reservation.date());
            requete.setObject(3, reservation.heureFin());
            requete.setObject(4, reservation.heureDebut());
            requete.setInt(5, idExclu);
            try (var resultat = requete.executeQuery()) {
                if (resultat.next()) throw new SalleIndisponibleException();
            }
        }
    }

    public boolean annuler(int id, int idUtilisateur) throws SQLException {
        String sql = "UPDATE Reservation SET statut = 'ANNULEE' WHERE id = ? AND idUtilisateur = ? AND statut = 'CONFIRMEE'";
        try (var connexion = base.ouvrir(); var requete = connexion.prepareStatement(sql)) {
            requete.setInt(1, id);
            requete.setInt(2, idUtilisateur);
            return requete.executeUpdate() > 0;
        }
    }

    public boolean supprimer(int id) throws SQLException {
        return supprimer(id, null);
    }

    public boolean supprimer(int id, int idUtilisateur) throws SQLException {
        return supprimer(id, Integer.valueOf(idUtilisateur));
    }

    private boolean supprimer(int id, Integer idUtilisateur) throws SQLException {
        String sql = "DELETE FROM Reservation WHERE id = ?" + (idUtilisateur == null ? "" : " AND idUtilisateur = ?");
        try (var connexion = base.ouvrir();
             var requete = connexion.prepareStatement(sql)) {
            requete.setInt(1, id);
            if (idUtilisateur != null) requete.setInt(2, idUtilisateur);
            return requete.executeUpdate() > 0;
        }
    }

    private void remplir(PreparedStatement requete, Reservation reservation) throws SQLException {
        requete.setInt(1, reservation.idUtilisateur());
        requete.setInt(2, reservation.idSalle());
        requete.setObject(3, reservation.date());
        requete.setObject(4, reservation.heureDebut());
        requete.setObject(5, reservation.heureFin());
        requete.setString(6, reservation.motif());
        requete.setString(7, reservation.statut());
    }
}

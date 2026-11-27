import java.io.Serializable;

public record Request(String action, String email, String motDePasse,
                      Reservation reservation, int idReservation, Salle salle) implements Serializable {
    private static final long serialVersionUID = 1L;

    public static final String AUTHENTIFIER = "AUTHENTIFIER", SALLES = "SALLES", AJOUTER = "AJOUTER",
            MODIFIER = "MODIFIER", ANNULER = "ANNULER", RESERVATIONS = "RESERVATIONS", SUPPRIMER = "SUPPRIMER",
            AJOUTER_SALLE = "AJOUTER_SALLE", MODIFIER_SALLE = "MODIFIER_SALLE", SUPPRIMER_SALLE = "SUPPRIMER_SALLE";

    public Request(String action, String email, String motDePasse, Reservation reservation, int idReservation) {
        this(action, email, motDePasse, reservation, idReservation, null);
    }
}

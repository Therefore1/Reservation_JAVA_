import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalTime;

public record Reservation(int id, int idUtilisateur, int idSalle, LocalDate date,
                          LocalTime heureDebut, LocalTime heureFin, String motif, String statut) implements Serializable {
    private static final long serialVersionUID = 1L;
}

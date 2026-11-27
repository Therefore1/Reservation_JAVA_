import java.io.Serializable;

public record Response(boolean succes, String message, String role,
                       Salle[] salles, Reservation[] reservations) implements Serializable {
    private static final long serialVersionUID = 1L;

    public static Response message(boolean succes, String message) {
        return new Response(succes, message, null, new Salle[0], new Reservation[0]);
    }
}

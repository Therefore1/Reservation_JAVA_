import java.io.Serializable;

public record Salle(int id, String nom, String type, int capacite, boolean disponible) implements Serializable {
    private static final long serialVersionUID = 1L;
}

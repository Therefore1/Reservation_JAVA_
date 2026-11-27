import java.io.Closeable;
import java.io.IOException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;

public class ReservationClient implements Closeable {
    private final Socket socket = new Socket();
    private final ObjectOutputStream sortie;
    private final ObjectInputStream entree;

    public ReservationClient() throws IOException {
        try {
            socket.connect(new InetSocketAddress("127.0.0.1", 5000), 3000);
            socket.setSoTimeout(10000);
            sortie = new ObjectOutputStream(socket.getOutputStream());
            sortie.flush();
            entree = new ObjectInputStream(socket.getInputStream());
            entree.setObjectInputFilter(ObjectInputFilter.Config.createFilter(
                    "maxdepth=8;maxarray=100000;Response;Salle;Reservation;java.time.Ser;java.time.LocalDate;java.time.LocalTime;!*"));
        } catch (IOException e) {
            fermerApresErreur(e);
            throw e;
        }
    }

    public synchronized Response envoyer(Request demande) throws IOException, ClassNotFoundException {
        try {
            sortie.reset();
            sortie.writeObject(demande);
            sortie.flush();
            if (entree.readObject() instanceof Response reponse) return reponse;
            throw new IOException("Réponse du serveur invalide.");
        } catch (IOException | ClassNotFoundException e) {
            fermerApresErreur(e);
            throw e;
        }
    }

    private void fermerApresErreur(Exception erreur) {
        try {
            close();
        } catch (IOException e) {
            erreur.addSuppressed(e);
        }
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }
}

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Cursor;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;

public class ReservationApp extends JFrame {
    private final CardLayout navigation = new CardLayout();
    private final JPanel cartes = new JPanel(navigation);
    private final JTabbedPane onglets = new JTabbedPane();
    private final JTextField email = new JTextField(22);
    private final JPasswordField motDePasse = new JPasswordField(22);
    private final JButton connexion = bouton("Se connecter", this::connecter);
    private final JLabel statistiquesSalles = new JLabel();
    private final JLabel statistiquesReservations = new JLabel();
    private final JTable tableauReservations = tableauDesReservations();
    private final JTable tableauSalles = tableau("ID", "Nom", "Type", "Capacité", "Disponible");
    private final JComboBox<String> choixSalle = new JComboBox<>();
    private final JTextField date = new JTextField(LocalDate.now().toString());
    private final JTextField debut = new JTextField("09:00");
    private final JTextField fin = new JTextField("10:00");
    private final JTextField motif = new JTextField();
    private final JTextField recherche = new JTextField(22);
    private final JTextField nomSalle = new JTextField();
    private final JTextField typeSalle = new JTextField();
    private final JTextField capaciteSalle = new JTextField();
    private final JCheckBox disponible = new JCheckBox("Disponible", true);
    private final JPanel panneauSalles;
    private ReservationClient client;
    private String compte;
    private boolean occupe;
    private Salle[] salles = new Salle[0];
    private Reservation[] reservations = new Reservation[0];

    private record Donnees(Salle[] salles, Reservation[] reservations) {}
    private record Session(ReservationClient client, String role, Donnees donnees) {}
    private record MiseAJour(String message, Donnees donnees) {}

    private static final class DemandeRefusee extends Exception {
        private DemandeRefusee(String message) {
            super(message);
        }
    }

    private ReservationApp() {
        super("Réservation de salles");
        JPanel identification = new JPanel(new GridBagLayout());
        JPanel blocConnexion = new JPanel(new BorderLayout(0, 10));
        blocConnexion.add(formulaire(new String[]{"E-mail", "Mot de passe"}, email, motDePasse), BorderLayout.CENTER);
        blocConnexion.add(barre(connexion), BorderLayout.SOUTH);
        identification.add(blocConnexion);
        motDePasse.addActionListener(e -> connecter());

        JPanel tableauDeBord = new JPanel(new GridLayout(2, 1, 0, 12));
        tableauDeBord.setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));
        tableauDeBord.add(statistiquesSalles);
        tableauDeBord.add(statistiquesReservations);
        JPanel accueil = new JPanel(new BorderLayout());
        accueil.add(tableauDeBord, BorderLayout.NORTH);
        onglets.addTab("Tableau de bord", accueil);
        onglets.addTab("Réservations", gestionReservations());
        panneauSalles = gestionSalles();

        JPanel espace = new JPanel(new BorderLayout());
        espace.add(barre(bouton("Actualiser", this::actualiser)), BorderLayout.NORTH);
        espace.add(onglets, BorderLayout.CENTER);
        cartes.add(identification, "connexion");
        cartes.add(espace, "espace");
        setContentPane(cartes);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setSize(810, 530);
        setLocationRelativeTo(null);
        setVisible(true);
    }

    private JPanel gestionReservations() {
        JPanel champs = formulaire(new String[]{"Salle", "Date (AAAA-MM-JJ)", "Début (HH:mm)", "Fin (HH:mm)", "Motif"},
                choixSalle, date, debut, fin, motif);
        JPanel haut = new JPanel(new BorderLayout());
        haut.add(champs, BorderLayout.CENTER);
        haut.add(barre(bouton("Ajouter", () -> enregistrerReservation(Request.AJOUTER)),
                bouton("Modifier", () -> enregistrerReservation(Request.MODIFIER)),
                bouton("Annuler la réservation", () -> retirerReservation(Request.ANNULER)),
                bouton("Supprimer", () -> retirerReservation(Request.SUPPRIMER))), BorderLayout.SOUTH);

        var tri = new TableRowSorter<>((DefaultTableModel) tableauReservations.getModel());
        tableauReservations.setRowSorter(tri);
        Runnable filtrer = () -> tri.setRowFilter(RowFilter.regexFilter("(?iu)" + Pattern.quote(recherche.getText().trim())));
        recherche.addActionListener(e -> filtrer.run());
        tableauReservations.getSelectionModel().addListSelectionListener(e -> {
            int ligne = tableauReservations.getSelectedRow();
            if (e.getValueIsAdjusting() || ligne == -1) return;
            Reservation reservation = reservations[tableauReservations.convertRowIndexToModel(ligne)];
            for (int i = 0; i < salles.length; i++) {
                if (salles[i].id() == reservation.idSalle()) choixSalle.setSelectedIndex(i);
            }
            date.setText(reservation.date().toString());
            debut.setText(reservation.heureDebut().toString());
            fin.setText(reservation.heureFin().toString());
            motif.setText(reservation.motif());
        });

        JPanel panneau = new JPanel(new BorderLayout());
        panneau.add(haut, BorderLayout.NORTH);
        panneau.add(new JScrollPane(tableauReservations), BorderLayout.CENTER);
        JPanel bas = new JPanel(new GridLayout(2, 1));
        bas.add(barre(recherche, bouton("Rechercher", filtrer)));
        bas.add(barre(bouton("Exporter CSV", this::exporterCsv), bouton("Sauvegarder en binaire", this::sauvegarder),
                bouton("Lire la sauvegarde", this::lireSauvegarde)));
        panneau.add(bas, BorderLayout.SOUTH);
        return panneau;
    }

    private JPanel gestionSalles() {
        JPanel haut = new JPanel(new BorderLayout());
        haut.add(formulaire(new String[]{"Nom", "Type", "Capacité"}, nomSalle, typeSalle, capaciteSalle), BorderLayout.CENTER);
        haut.add(barre(disponible, bouton("Ajouter une salle", () -> gererSalle(Request.AJOUTER_SALLE)),
                bouton("Modifier la salle", () -> gererSalle(Request.MODIFIER_SALLE)),
                bouton("Supprimer la salle", () -> gererSalle(Request.SUPPRIMER_SALLE))), BorderLayout.SOUTH);

        tableauSalles.getSelectionModel().addListSelectionListener(e -> {
            int ligne = tableauSalles.getSelectedRow();
            if (e.getValueIsAdjusting() || ligne == -1) return;
            Salle salle = salles[ligne];
            nomSalle.setText(salle.nom());
            typeSalle.setText(salle.type());
            capaciteSalle.setText(Integer.toString(salle.capacite()));
            disponible.setSelected(salle.disponible());
        });

        JPanel panneau = new JPanel(new BorderLayout());
        panneau.add(haut, BorderLayout.NORTH);
        panneau.add(new JScrollPane(tableauSalles), BorderLayout.CENTER);
        return panneau;
    }

    private void connecter() {
        if (occupe) return;
        String identifiant = email.getText().trim();
        String secret = new String(motDePasse.getPassword());
        motDePasse.setText("");
        executer(() -> {
            ReservationClient nouveau = new ReservationClient();
            try {
                Response reponse = verifier(nouveau.envoyer(new Request(Request.AUTHENTIFIER, identifiant, secret, null, 0)));
                return new Session(nouveau, reponse.role(), charger(nouveau));
            } catch (Exception e) {
                try (nouveau) {
                    throw e;
                }
            }
        }, session -> {
            client = session.client();
            compte = identifiant.toLowerCase(Locale.ROOT);
            onglets.remove(panneauSalles);
            if ("ADMIN".equals(session.role())) onglets.addTab("Salles", panneauSalles);
            afficher(session.donnees());
            onglets.setSelectedIndex(0);
            navigation.show(cartes, "espace");
        });
    }

    private Donnees charger(ReservationClient session) throws Exception {
        Salle[] listeSalles = verifier(session.envoyer(new Request(Request.SALLES, null, null, null, 0))).salles();
        Reservation[] listeReservations = verifier(session.envoyer(
                new Request(Request.RESERVATIONS, null, null, null, 0))).reservations();
        return new Donnees(listeSalles, listeReservations);
    }

    private void actualiser() {
        ReservationClient session = client;
        if (session != null) executer(() -> charger(session), this::afficher);
    }

    private void modifier(Request demande) {
        ReservationClient session = client;
        if (session == null) return;
        executer(() -> {
            Response reponse = verifier(session.envoyer(demande));
            return new MiseAJour(reponse.message(), charger(session));
        }, miseAJour -> {
            afficher(miseAJour.donnees());
            JOptionPane.showMessageDialog(this, miseAJour.message());
        });
    }

    private void enregistrerReservation(String action) {
        int id = Request.AJOUTER.equals(action) ? 0 : idReservationSelectionnee();
        if (id < 0) return;
        int indice = choixSalle.getSelectedIndex();
        if (indice < 0) {
            erreur("Choisissez une salle.");
            return;
        }
        try {
            Reservation reservation = new Reservation(id, 0, salles[indice].id(), LocalDate.parse(date.getText().trim()),
                    LocalTime.parse(debut.getText().trim()), LocalTime.parse(fin.getText().trim()), motif.getText().trim(), "CONFIRMEE");
            modifier(new Request(action, null, null, reservation, id));
        } catch (DateTimeParseException e) {
            erreur("Utilisez AAAA-MM-JJ pour la date et HH:mm pour les heures.");
        }
    }

    private int idReservationSelectionnee() {
        int ligne = tableauReservations.getSelectedRow();
        if (ligne >= 0) return reservations[tableauReservations.convertRowIndexToModel(ligne)].id();
        erreur("Sélectionnez une réservation dans le tableau.");
        return -1;
    }

    private void retirerReservation(String action) {
        int id = idReservationSelectionnee();
        String question = Request.ANNULER.equals(action) ? "Annuler la réservation ?" : "Supprimer la réservation ?";
        if (id >= 0 && confirmer(question)) modifier(new Request(action, null, null, null, id));
    }

    private void gererSalle(String action) {
        int ligne = tableauSalles.getSelectedRow();
        boolean ajout = Request.AJOUTER_SALLE.equals(action);
        if (!ajout && ligne < 0) {
            erreur("Sélectionnez une salle dans le tableau.");
            return;
        }
        if (Request.SUPPRIMER_SALLE.equals(action)) {
            if (confirmer("Supprimer la salle ?")) modifier(new Request(action, null, null, null, 0, salles[ligne]));
            return;
        }
        try {
            Salle salle = new Salle(ajout ? 0 : salles[ligne].id(), nomSalle.getText().trim(), typeSalle.getText().trim(),
                    Integer.parseInt(capaciteSalle.getText().trim()), disponible.isSelected());
            modifier(new Request(action, null, null, null, 0, salle));
        } catch (NumberFormatException e) {
            erreur("La capacité doit être un nombre entier.");
        }
    }

    private void exporterCsv() {
        Path dossier = dossierFichiers();
        Reservation[] liste = reservations;
        traiterFichier("EXPORT_CSV", () -> FichiersReservations.exporterCsv(dossier, liste), this::afficherChemin);
    }

    private void sauvegarder() {
        Path dossier = dossierFichiers();
        Reservation[] liste = reservations;
        traiterFichier("SAUVEGARDE_BINAIRE", () -> FichiersReservations.sauvegarder(dossier, liste), this::afficherChemin);
    }

    private void lireSauvegarde() {
        Path dossier = dossierFichiers();
        traiterFichier("LECTURE_BINAIRE", () -> FichiersReservations.lire(dossier), liste -> {
            JTable archive = tableauDesReservations();
            remplirTableau(archive, liste);
            JOptionPane.showMessageDialog(this, new JScrollPane(archive), "Réservations sauvegardées",
                    JOptionPane.INFORMATION_MESSAGE);
        });
    }

    private void afficherChemin(Path chemin) {
        JOptionPane.showMessageDialog(this, "Fichier enregistré dans :\n" + chemin);
    }

    private Path dossierFichiers() {
        return Path.of("exports", "compte-" + URLEncoder.encode(compte, StandardCharsets.UTF_8));
    }

    private <T> void traiterFichier(String operation, Callable<T> travail, Consumer<T> suite) {
        String utilisateur = compte;
        executer(() -> {
            try {
                T resultat = travail.call();
                FichiersReservations.journaliser(utilisateur, operation, true, "Opération terminée.");
                return resultat;
            } catch (IOException | ClassNotFoundException e) {
                FichiersReservations.journaliser(utilisateur, operation, false, e.getMessage());
                throw new DemandeRefusee("Erreur de fichier : " + e.getMessage());
            }
        }, suite);
    }

    private void afficher(Donnees donnees) {
        tableauReservations.clearSelection();
        tableauSalles.clearSelection();
        salles = donnees.salles();
        reservations = donnees.reservations();
        choixSalle.removeAllItems();
        var modeleSalles = (DefaultTableModel) tableauSalles.getModel();
        modeleSalles.setRowCount(0);
        for (Salle salle : salles) {
            choixSalle.addItem(libelleSalle(salle));
            modeleSalles.addRow(new Object[]{salle.id(), salle.nom(), salle.type(), salle.capacite(), salle.disponible() ? "Oui" : "Non"});
        }
        remplirTableau(tableauReservations, reservations);
        long libres = Arrays.stream(salles).filter(Salle::disponible).count();
        long confirmees = Arrays.stream(reservations).filter(r -> "CONFIRMEE".equals(r.statut())).count();
        long annulees = Arrays.stream(reservations).filter(r -> "ANNULEE".equals(r.statut())).count();
        statistiquesSalles.setText("Salles : " + salles.length + " (" + libres + " disponibles)");
        statistiquesReservations.setText("Réservations : " + reservations.length + " (" + confirmees + " confirmées, " + annulees + " annulées)");
    }

    private void remplirTableau(JTable tableau, Reservation[] liste) {
        var modeleReservations = (DefaultTableModel) tableau.getModel();
        modeleReservations.setRowCount(0);
        for (Reservation reservation : liste) {
            String nom = Arrays.stream(salles).filter(s -> s.id() == reservation.idSalle()).map(Salle::nom)
                    .findFirst().orElse(Integer.toString(reservation.idSalle()));
            modeleReservations.addRow(new Object[]{reservation.id(), nom, reservation.date(), reservation.heureDebut(),
                    reservation.heureFin(), reservation.motif(), reservation.statut()});
        }
    }

    private static String libelleSalle(Salle salle) {
        return salle.nom() + (salle.disponible() ? "" : " (indisponible)");
    }

    private <T> void executer(Callable<T> travail, Consumer<T> suite) {
        if (occupe) return;
        occupe = true;
        connexion.setEnabled(false);
        setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return travail.call();
            }

            @Override
            protected void done() {
                occupe = false;
                connexion.setEnabled(true);
                setCursor(Cursor.getDefaultCursor());
                try {
                    suite.accept(get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    erreur("Opération interrompue.");
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    if (cause instanceof IOException || cause instanceof ClassNotFoundException) {
                        client = null;
                        navigation.show(cartes, "connexion");
                        erreur("Impossible de joindre le serveur. Vérifiez qu’il est démarré, puis reconnectez-vous.");
                    } else {
                        erreur(cause.getMessage());
                    }
                }
            }
        }.execute();
    }

    private static Response verifier(Response reponse) throws DemandeRefusee {
        if (!reponse.succes()) throw new DemandeRefusee(reponse.message());
        return reponse;
    }

    private boolean confirmer(String message) {
        Object[] choix = {"Oui", "Non"};
        return JOptionPane.showOptionDialog(this, message, getTitle(), JOptionPane.YES_NO_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, choix, choix[1]) == 0;
    }

    private void erreur(String message) {
        JOptionPane.showMessageDialog(this, message, getTitle(), JOptionPane.ERROR_MESSAGE);
    }

    private static JTable tableau(String... colonnes) {
        JTable tableau = new JTable(new DefaultTableModel(colonnes, 0));
        tableau.setDefaultEditor(Object.class, null);
        tableau.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        return tableau;
    }

    private static JTable tableauDesReservations() {
        return tableau("ID", "Salle", "Date", "Début", "Fin", "Motif", "Statut");
    }

    private static JPanel formulaire(String[] libelles, JComponent... champs) {
        JPanel panneau = new JPanel(new GridLayout(0, 2, 6, 6));
        panneau.setBorder(BorderFactory.createEmptyBorder(10, 10, 0, 10));
        for (int i = 0; i < champs.length; i++) {
            JLabel libelle = new JLabel(libelles[i]);
            libelle.setLabelFor(champs[i]);
            panneau.add(libelle);
            panneau.add(champs[i]);
        }
        return panneau;
    }

    private static JPanel barre(JComponent... composants) {
        JPanel barre = new JPanel();
        for (JComponent composant : composants) barre.add(composant);
        return barre;
    }

    private static JButton bouton(String texte, Runnable action) {
        JButton bouton = new JButton(texte);
        bouton.addActionListener(e -> action.run());
        return bouton;
    }

    public static void main(String[] args) {
        if (args.length == 1 && "serveur".equals(args[0])) {
            ReservationServer.main(new String[0]);
            return;
        }
        SwingUtilities.invokeLater(ReservationApp::new);
    }
}

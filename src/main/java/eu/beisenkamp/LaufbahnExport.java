package eu.beisenkamp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyManagementException;
import java.security.NoSuchAlgorithmException;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.Properties;

public class LaufbahnExport {

    private final String baseUrl;
    private final String username;
    private final String password;
    private final String schema;
    private final String abiturjahrgang;

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public LaufbahnExport() throws NoSuchAlgorithmException, KeyManagementException, IOException {
        Properties props = new Properties();
        try {
            props.load(new FileInputStream("config.properties"));
        } catch (FileNotFoundException e) {
            // Kopiere config.properties aus resources in das Arbeitsverzeichnis
            try (InputStream defaultInput = getClass().getClassLoader().getResourceAsStream("config.properties");
                 FileWriter fw = new FileWriter("config.properties")) {
                if (defaultInput == null) {
                    throw new RuntimeException("config.properties in resources nicht gefunden.");
                }
                byte[] buffer = new byte[1024];
                int bytesRead;
                while ((bytesRead = defaultInput.read(buffer)) != -1) {
                    fw.write(new String(buffer, 0, bytesRead));
                }
            }
            String message = "config.properties wurde nicht gefunden. Eine Standard-Konfiguration wurde in das Arbeitsverzeichnis kopiert. Bitte passen Sie die Werte an und starten Sie das Programm erneut.";
            JOptionPane.showMessageDialog(null, message, "Konfiguration", JOptionPane.INFORMATION_MESSAGE);
            throw new RuntimeException(message);
        }
        this.baseUrl = props.getProperty("baseUrl");
        this.username = props.getProperty("username");
        this.password = props.getProperty("password");
        this.schema = props.getProperty("schema");
        this.abiturjahrgang = props.getProperty("abiturjahrgang");

        // SSL-Kontext für selbstsignierte Zertifikate
        SSLContext sslContext = SSLContext.getInstance("TLS");
        TrustManager[] trustAllCerts = new TrustManager[]{
            new X509TrustManager() {
                public X509Certificate[] getAcceptedIssuers() { return null; }
                public void checkClientTrusted(X509Certificate[] certs, String authType) {}
                public void checkServerTrusted(X509Certificate[] certs, String authType) {}
            }
        };
        sslContext.init(null, trustAllCerts, new java.security.SecureRandom());
        this.httpClient = HttpClient.newBuilder()
                .sslContext(sslContext)
                .build();
    }

    public static void main(String[] args) {
        System.out.println("Start");
        try {
            LaufbahnExport exporter = new LaufbahnExport();
            exporter.showGui();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void showGui() {
        JFrame frame = new JFrame("Fächerwahlen Export");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(500, 250);
        frame.setLayout(new GridLayout(6, 2));

        JLabel labelAbitur = new JLabel("Abiturjahrgang:");
        JTextField textAbitur = new JTextField(abiturjahrgang);

        JLabel labelPeriode = new JLabel("Periode:");
        JComboBox<String> comboPeriode = new JComboBox<>(new String[]{"EF.1", "EF.2", "Q1.1", "Q1.2", "Q2.1", "Q2.2"});

        JLabel labelJahr = new JLabel("Schuljahr:");
        JTextField textJahr = new JTextField("2026");

        JButton buttonChooseFile = new JButton("Speicherort wählen");
        JTextField textFilePath = new JTextField("Schuelerleistungsdaten.dat");

        JButton buttonExport = new JButton("Fächerwahlen exportieren");

        buttonChooseFile.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                JFileChooser fileChooser = new JFileChooser();
                fileChooser.setDialogTitle("Speicherort wählen");
                fileChooser.setSelectedFile(new File("Schuelerleistungsdaten.dat"));
                int result = fileChooser.showSaveDialog(frame);
                if (result == JFileChooser.APPROVE_OPTION) {
                    textFilePath.setText(fileChooser.getSelectedFile().getAbsolutePath());
                }
            }
        });

        buttonExport.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                String selectedAbitur = textAbitur.getText();
                String selectedPeriode = (String) comboPeriode.getSelectedItem();
                String selectedJahr = textJahr.getText();
                String selectedPath = textFilePath.getText();
                try {
                    exportLaufbahnDaten(selectedAbitur, selectedPeriode, selectedJahr, selectedPath);
                    JOptionPane.showMessageDialog(frame, "Export erfolgreich abgeschlossen!", "Erfolg", JOptionPane.INFORMATION_MESSAGE);
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(frame, "Fehler beim Export: " + ex.getMessage(), "Fehler", JOptionPane.ERROR_MESSAGE);
                }
            }
        });

        frame.add(labelAbitur);
        frame.add(textAbitur);
        frame.add(labelPeriode);
        frame.add(comboPeriode);
        frame.add(labelJahr);
        frame.add(textJahr);
        frame.add(buttonChooseFile);
        frame.add(textFilePath);
        frame.add(new JLabel()); // Leer
        frame.add(buttonExport);

        frame.setVisible(true);
    }

    private void exportLaufbahnDaten(String abiturjahr, String periode, String schuljahr, String outputPath) throws IOException, InterruptedException {
        // Schüler holen
        String schuelerUrl = baseUrl + "/db/" + schema + "/gost/abiturjahrgang/" + abiturjahr + "/schueler";
        JsonNode schuelerResponse = makeApiCall(schuelerUrl);

        try (FileWriter writer = new FileWriter(outputPath)) {
            // Header schreiben
            String header = "Nachname|Vorname|Geburtsdatum|Jahr|Abschnitt|Fach|Fachlehrer|Kursart|Kurs|Note|Abiturfach|Wochenstd.|Externe Schulnr|Zusatzkraft|Wochenstd. ZK|Jahrgang|Jahrgänge|Fehlstd.|unentsch. Fehlstd.";
            writer.write(header + "\n");

            for (JsonNode schueler : schuelerResponse) {
                long schuelerId = schueler.get("id").asLong();
                String laufbahnUrl = baseUrl + "/db/" + schema + "/gost/schueler/" + schuelerId + "/laufbahnplanung/daten";
                JsonNode laufbahnData = makeApiCall(laufbahnUrl);

                // Für jeden Fach eine Zeile schreiben
                writeFachLines(writer, schueler, laufbahnData, periode, schuljahr);
            }
        }
    }

    private void writeFachLines(FileWriter writer, JsonNode schueler, JsonNode laufbahnData, String periode, String schuljahr) throws IOException {
        // Extrahiere Felder aus schueler
        String nachname = schueler.get("nachname").asText();
        String vorname = schueler.get("vorname").asText();
        String geburtsdatumRaw = schueler.get("geburtsdatum") != null && !schueler.get("geburtsdatum").isNull() ? schueler.get("geburtsdatum").asText() : "";
        String geburtsdatum = formatDate(geburtsdatumRaw);
        String jahrgang = schueler.get("jahrgang").asText();
        String jahr = schuljahr;
        String abschnitt = String.valueOf(periode.charAt(periode.length() - 1));

        // Index basierend auf periode
        int index = getIndexFromPeriode(periode);

        // Fachbelegungen aus laufbahnData.schueler[0].fachbelegungen
        if (laufbahnData.has("schueler") && laufbahnData.get("schueler").size() > 0) {
            JsonNode schuelerLp = laufbahnData.get("schueler").get(0);
            if (schuelerLp.has("fachbelegungen")) {
                for (JsonNode fachBelegung : schuelerLp.get("fachbelegungen")) {
                    long fachID = fachBelegung.get("fachID").asLong();
                    // Finde Fachdetails aus faecher
                    FachDetails fachDetails = getFachDetails(laufbahnData, fachID);
                    if (fachDetails == null) continue;

                    // Kursart aus dem Array
                    String kursart = null;
                    if (fachBelegung.has("kursart") && fachBelegung.get("kursart").size() > index) {
                        kursart = fachBelegung.get("kursart").get(index).asText();
                    }

                    // Wenn kursart null, überspringe
                    if (kursart == null || "null".equals(kursart)) {
                        continue;
                    }

                    String kursartStr;
                    if (fachBelegung.has("abiturFach") && !fachBelegung.get("abiturFach").isNull() && index >= 2) {
                        // Verwende abiturFach Nummer mit Mapping
                        int abiturFachNum = fachBelegung.get("abiturFach").asInt();
                        kursartStr = mapAbiturFach(abiturFachNum);
                    } else {
                        // Schriftlich für GKS/GKM
                        boolean schriftlich = false;
                        if (fachBelegung.has("schriftlich") && fachBelegung.get("schriftlich").size() > index) {
                            schriftlich = fachBelegung.get("schriftlich").get(index).asBoolean();
                        }
                        String kursartSuffix = schriftlich ? "S" : "M";
                        kursartStr = kursart + kursartSuffix;
                    }

                    String wochenstd = String.valueOf(fachDetails.wochenstunden);

                    // Baue die Zeile
                    String line = nachname + "|" + vorname + "|" + geburtsdatum + "|" + jahr + "|" + abschnitt + "|" +
                                  fachDetails.kuerzel + "||" + kursartStr + "|||||"+ wochenstd + "|||||" + jahrgang + "|||";
                    System.out.println("Schreibe Zeile: " + line);
                    writer.write(line + "\n");
                }
            }
        }
    }

    private int getIndexFromPeriode(String periode) {
        switch (periode) {
            case "EF.1": return 0;
            case "EF.2": return 1;
            case "Q1.1": return 2;
            case "Q1.2": return 3;
            case "Q2.1": return 4;
            case "Q2.2": return 5;
            default: return 0;
        }
    }

    private String formatDate(String date) {
        if (date.isEmpty()) return "";
        // Von YYYY-MM-DD zu DD.MM.YYYY
        String[] parts = date.split("-");
        if (parts.length == 3) {
            return parts[2] + "." + parts[1] + "." + parts[0];
        }
        return date;
    }

    private static class FachDetails {
        String kuerzel;
        int wochenstunden;

        FachDetails(String kuerzel, int wochenstunden) {
            this.kuerzel = kuerzel;
            this.wochenstunden = wochenstunden;
        }
    }

    private FachDetails getFachDetails(JsonNode laufbahnData, long fachID) {
        if (laufbahnData.has("faecher")) {
            for (JsonNode fach : laufbahnData.get("faecher")) {
                if (fach.get("id").asLong() == fachID) {
                    String kuerzel = fach.get("kuerzel").asText();
                    int wochenstunden = fach.get("wochenstundenQualifikationsphase").asInt();
                    return new FachDetails(kuerzel, wochenstunden);
                }
            }
        }
        return null;
    }

    private JsonNode makeApiCall(String url) throws IOException, InterruptedException {
        System.out.println("Aufruf: " + url);
        String auth = username + ":" + password;
        String encodedAuth = Base64.getEncoder().encodeToString(auth.getBytes());

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .header("Authorization", "Basic " + encodedAuth)
                .header("Accept", "application/json")
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        System.out.println("Status: " + response.statusCode());
        System.out.println("Body: " + response.body());
        if (response.statusCode() != 200) {
            throw new RuntimeException("API-Aufruf fehlgeschlagen: " + response.statusCode() + " " + response.body());
        }

        return objectMapper.readTree(response.body());
    }

    private String getFachName(JsonNode laufbahnData, long fachID) {
        if (laufbahnData.has("faecher")) {
            for (JsonNode fach : laufbahnData.get("faecher")) {
                if (fach.get("id").asLong() == fachID) {
                    return fach.get("kuerzel").asText();
                }
            }
        }
        return "Unbekannt";
    }

    private String mapAbiturFach(int abiturFachNum) {
        // Mapping für Abiturfächer
        switch (abiturFachNum) {
            case 1: return "LK1";
            case 2: return "LK2";
            case 3: return "AB3";
            case 4: return "AB4";
            default: return "Unbekannt";
        }
    }
}

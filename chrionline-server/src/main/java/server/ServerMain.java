package server;

import chrionline.BaseDonnees;
import services.MailService;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.sql.SQLException;
import java.util.Enumeration;
import java.util.List;
import java.util.Optional;

/**
 * Point d’entrée du serveur socket ChriOnline : charge la config e-mail, vérifie MySQL, écoute sur un port TCP
 * et lance un {@link ClientHandler} par connexion ; annonce le service sur le LAN (multicast / broadcast).
 */
public class ServerMain {

    private static volatile boolean lanAnnouncerStarted;

    /**
     * Démarre le serveur sur le port indiqué (défaut 6000) : {@code java ... ServerMain [port]}.
     */
    public static void main(String[] args) {
        int port = 6000;
        if (args.length >= 1) {
            try {
                port = Integer.parseInt(args[0].trim());
            } catch (NumberFormatException ignored) {
            }
        }
        try {
            System.out.println("ChriOnline socket server");
            MailService.reload();
            MailService.logMailDiagnostics();
            if (MailService.isMailConfigured()) {
                System.out.println("Mail SMTP/API : configuration chargée (envoi possible).");
            } else {
                System.out.println(
                        "Mail : non configuré (SMTP sans mot de passe ou host vide, ou Resend) — codes en console.");
            }
            System.out.println("Connecting to MySQL on this machine (127.0.0.1:3306/chrionline)...");
            try {
                BaseDonnees.verifyConnection();
                System.out.println("MySQL OK — catalogue, comptes et commandes utilisent cette base.");
            } catch (SQLException e) {
                System.err.println("Echec connexion MySQL sur cette machine. Demarrez MySQL et la base chrionline.");
                e.printStackTrace();
                System.exit(1);
                return;
            }

            InetAddress bind = InetAddress.getByName("0.0.0.0");
            try (ServerSocket serverSocket = new ServerSocket(port, 200, bind)) {
                System.out.println("Listening on ALL interfaces, port " + port + " (LAN, WAN port-forward, etc.)");
                System.out.println("MySQL reste sur 127.0.0.1 sur cette machine — les clients n’utilisent que ce port TCP.");
                List<String> ips = NetworkInfo.localIPv4Addresses();
                if (ips.isEmpty()) {
                    System.out.println(
                            "Aucune IPv4 « LAN » détectée (seulement loopback / VirtualBox host-only ?). "
                                    + "Connectez le Wi‑Fi ou Ethernet, ou désactivez l’adaptateur host-only inutile.");
                    System.out.println(
                            "  (Les adresses 192.168.56.x sont du VirtualBox — invisibles pour les autres PC.)");
                } else {
                    System.out.println(
                            "Clients (JavaFX) : utilisez une de ces adresses (pas localhost), même sur ce PC :");
                    for (String ip : ips) {
                        System.out.println("  -> " + ip + ":" + port);
                    }
                }
                System.out.println(
                        "WAN : redirection TCP "
                                + port
                                + " vers ce PC + IP publique ou DNS dans le client (multicast ne traverse pas Internet).");
                Optional<String> pub = PublicIpHint.fetchPublicIpv4();
                if (pub.isPresent()) {
                    System.out.println();
                    System.out.println("=== Clients sur un AUTRE réseau (autre Wi‑Fi, 4G, autre ville) ===");
                    System.out.println(
                            "Les IP 192.168.x / 10.x ci-dessus ne sont PAS des adresses Internet : elles ne "
                                    + "fonctionnent que sur VOTRE réseau local.");
                    System.out.println(
                            "Depuis l'extérieur, il faut l'IP publique du routeur + redirection de port TCP "
                                    + port
                                    + " vers ce PC.");
                    System.out.println("IP publique (aperçu sortant) : " + pub.get() + "  ->  client : " + pub.get() + ":" + port);
                    System.out.println(
                            "(Si ça ne marche pas : pare-feu Windows, pare-feu du routeur, ou box en CGNAT sans "
                                    + "IPv4 publique — essayez IPv4 du FAI, VPN type Tailscale, ou hébergement cloud.)");
                    System.out.println();
                } else {
                    System.out.println(
                            "(IP publique non détectée — vérifiez la connexion ou cherchez « what is my ip » dans un navigateur.)");
                }
                System.out.println("Waiting for client connections...");
                System.out.println(
                        "Pare-feu Windows : autorisez TCP entrant sur le port "
                                + port
                                + " (et UDP "
                                + LanDiscoveryProtocol.MULTICAST_PORT
                                + " si la détection LAN échoue).");
                System.out.println(
                        "  Exemple (invite admin) : netsh advfirewall firewall add rule name=\"ChriOnline TCP\" "
                                + "dir=in action=allow protocol=TCP localport="
                                + port);
                startLanDiscoveryAnnouncer(port);
                while (true) {
                    Socket clientSocket = serverSocket.accept();
                    System.out.println("Client connected : " + clientSocket.getInetAddress());
                    ClientHandler handler = new ClientHandler(clientSocket);
                    new Thread(handler).start();
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    /**
     * Envoie périodiquement des annonces multicast (et secours broadcast) pour que les clients JavaFX
     * {@link ui.LanDiscoveryClient} découvrent l’adresse du serveur sur le même LAN.
     */
    private static void startLanDiscoveryAnnouncer(int serverPort) {
        if (lanAnnouncerStarted) {
            return;
        }
        lanAnnouncerStarted = true;
        Thread t =
                new Thread(
                        () -> {
                            try {
                                InetAddress group =
                                        InetAddress.getByName(LanDiscoveryProtocol.MULTICAST_GROUP);
                                try (DatagramSocket socket = new DatagramSocket()) {
                                    socket.setBroadcast(true);
                                    InetAddress broadcastGlobal =
                                            InetAddress.getByName("255.255.255.255");
                                    while (true) {
                                        List<String> ips = NetworkInfo.localIPv4Addresses();
                                        if (ips.isEmpty()) {
                                            Thread.sleep(2000);
                                            continue;
                                        }
                                        for (String ip : ips) {
                                            byte[] data = LanDiscoveryProtocol.encode(ip, serverPort);
                                            DatagramPacket packet =
                                                    new DatagramPacket(
                                                            data,
                                                            data.length,
                                                            group,
                                                            LanDiscoveryProtocol.MULTICAST_PORT);
                                            socket.send(packet);
                                            // Broadcast fallback (some Wi‑Fi / APs block multicast)
                                            try {
                                                DatagramPacket broad =
                                                        new DatagramPacket(
                                                                data,
                                                                data.length,
                                                                broadcastGlobal,
                                                                LanDiscoveryProtocol.MULTICAST_PORT);
                                                socket.send(broad);
                                            } catch (Exception ignored) {
                                            }
                                            sendSubnetDirectedBroadcasts(socket, data);
                                        }
                                        Thread.sleep(2000);
                                    }
                                }
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            } catch (Exception e) {
                                System.err.println("LAN discovery announcer stopped: " + e.getMessage());
                            }
                        },
                        "chrionline-lan-announce");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Envoie aussi sur les adresses de broadcast dirigées par sous-réseau (ex. 192.168.1.255) lorsque le multicast
     * global est filtré.
     */
    private static void sendSubnetDirectedBroadcasts(DatagramSocket socket, byte[] data) {
        try {
            Enumeration<NetworkInterface> en = NetworkInterface.getNetworkInterfaces();
            while (en.hasMoreElements()) {
                NetworkInterface ni = en.nextElement();
                if (!ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress b = ia.getBroadcast();
                    if (b == null) {
                        continue;
                    }
                    try {
                        DatagramPacket p =
                                new DatagramPacket(
                                        data, data.length, b, LanDiscoveryProtocol.MULTICAST_PORT);
                        socket.send(p);
                    } catch (Exception ignored) {
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }
}

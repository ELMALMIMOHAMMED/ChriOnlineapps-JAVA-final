package server;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;

import common.Message;
import common.JsonUtil;

/**
 * Traite une connexion TCP client : lit des lignes JSON ({@link Message}), passe par {@link RequestRouter},
 * renvoie la réponse JSON sur la même socket.
 */
public class ClientHandler implements Runnable {

    private Socket socket;

    /** @param socket connexion acceptée par le {@link java.net.ServerSocket} du serveur */
    public ClientHandler(Socket socket) {
        this.socket = socket;
    }

    /** Boucle lecture / routage / écriture jusqu’à fermeture du client. */
    @Override
    public void run() {
        try {
            BufferedReader input =
                    new BufferedReader(new InputStreamReader(socket.getInputStream()));
            PrintWriter output = new PrintWriter(socket.getOutputStream(), true);

            System.out.println("Handler started for : " + socket.getInetAddress());

            String request;
            while ((request = input.readLine()) != null) {
                System.out.println("Request received : " + request);
                Message message = JsonUtil.fromJson(request);
                Message response = RequestRouter.route(message);
                String jsonResponse = JsonUtil.toJson(response);
                System.out.println("Response sent : " + jsonResponse);
                output.println(jsonResponse);
            }

        } catch (Exception e) {
            System.out.println("Client disconnected unexpectedly");
        } finally {
            try {
                socket.close();
                System.out.println("Connection closed : " + socket.getInetAddress());
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }
}

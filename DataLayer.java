// DataLayer
// Esports Tournament Management System
// ISTE 330 - Group 1
//
// Everything that talks to the database is in this class:
//   - connecting / disconnecting
//   - password hashing (salted SHA-256)
//   - login, CRUD, search (PreparedStatement)
//   - the 5 stored procedures (CallableStatement)
//   - join requests (a player asks, the coach answers)
//   - the 5 reports (ResultSet + ResultSetMetaData)

import java.io.File;
import java.math.BigDecimal;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.*;
import java.util.ArrayList;
import java.util.Properties;

public class DataLayer {

    Connection conn;

    final String DEFAULT_DRIVER = "com.mysql.cj.jdbc.Driver";
    final String URL = "jdbc:mysql://localhost:3306/esports_tms"
                     + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC";

    public static final String DIRECTOR = "DIRECTOR";
    public static final String COACH = "COACH";
    public static final String PLAYER = "PLAYER";

    private final SecureRandom random = new SecureRandom();

    public DataLayer() {
    }

    // =====================================================================
    // CONNECTION
    // =====================================================================

    // Where the MySQL driver (mysql-connector-j-*.jar) was found. The jar can be anywhere on the computer:
    // the program looks on the classpath, next to the program, in the place it was found last time,
    // in -Dmysql.jar=... or the MYSQL_JAR variable, and then in the usual user folders.
    // If it is still not found, driverMissing is true and the window asks the user to pick the jar.
    public File driverJar = null;
    public boolean driverMissing = false;
    private Driver jarDriver = null;
    private static final java.util.prefs.Preferences JAR_PREFS =
            java.util.prefs.Preferences.userRoot().node("esports_tms_group1");

    public boolean connect(String userName, String password) {
        conn = null;
        driverMissing = false;
        try {
            Driver driver = null;
            try {
                Class.forName(DEFAULT_DRIVER);
            } catch (ClassNotFoundException cnfe) {
                driver = driverFromJar();
                if (driver == null) {
                    driverMissing = true;
                    System.out.println("ERROR: MySQL JDBC driver (mysql-connector-j-*.jar) not found.");
                    System.out.println("Pick the jar when the program asks, or start it with -Dmysql.jar=<path to jar>.");
                    return false;
                }
            }
            if (driver == null) {
                conn = DriverManager.getConnection(URL, userName, password);
            } else {
                Properties login = new Properties();
                login.setProperty("user", userName);
                login.setProperty("password", password);
                conn = driver.connect(URL, login);
            }
            System.out.println("\nConnected to database esports_tms.\n");
        } catch (SQLException sqle) {
            System.out.println("ERROR connecting to MySQL -> " + sqle.getMessage());
            if (sqle.getMessage() != null && sqle.getMessage().contains("Unknown database")) {
                System.out.println("Run esports_tms.sql in MySQL first - it creates the database.");
            }
        }
        return (conn != null);
    }

    // SHA-256 of the mysql-connector-j-9.0.0.jar we hand in. A jar the program finds on its own is only
    // loaded if it is exactly this file, so a different file with the same name is never run.
    private static final String DRIVER_SHA256 = "a221c4106b7fe68a45912cdbf8351f1b43ad3c53a43c3bc966181cc14f86fa30";

    private Driver driverFromJar() {
        if (jarDriver != null) {
            return jarDriver;
        }
        // 1. a jar the user chose on purpose: picked in the window, -Dmysql.jar=..., or MYSQL_JAR
        ArrayList<File> chosen = new ArrayList<>();
        if (driverJar != null) chosen.add(driverJar);
        if (System.getProperty("mysql.jar") != null) chosen.add(new File(System.getProperty("mysql.jar")));
        if (System.getenv("MYSQL_JAR") != null) chosen.add(new File(System.getenv("MYSQL_JAR")));
        for (File f : chosen) {
            if (f.isDirectory()) {
                f = jarIn(f, 0, 0, false);
            }
            if (f != null && f.isFile() && (jarDriver = loadJar(f)) != null) return jarDriver;
        }
        // 2. the jar used last time, only if the file has not changed since
        String saved = JAR_PREFS.get("driverJar", null);
        String savedHash = JAR_PREFS.get("driverJarSha256", "");
        if (saved != null) {
            File f = new File(saved);
            String h = sha256(f);
            if (h != null && (h.equals(savedHash) || h.equals(DRIVER_SHA256)) && (jarDriver = loadJar(f)) != null) {
                return jarDriver;
            }
        }
        // 3. found on its own: next to the program, then the usual user folders (a few levels deep).
        //    Only the exact mysql-connector-j-9.0.0.jar we hand in is accepted (checked by its SHA-256).
        ArrayList<File> folders = new ArrayList<>();
        folders.add(new File("."));
        try {
            File classFolder = new File(DataLayer.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            folders.add(classFolder);
            folders.add(classFolder.getParentFile());
        } catch (Exception e) {
        }
        File home = new File(System.getProperty("user.home"));
        for (String sub : new String[] {"Downloads", "Desktop", "Documents", "OneDrive", ""}) {
            folders.add(sub.isEmpty() ? home : new File(home, sub));
        }
        for (File folder : folders) {
            File jar = jarIn(folder, 0, folder.equals(home) ? 2 : 4, true);
            if (jar != null && (jarDriver = loadJar(jar)) != null) return jarDriver;
        }
        return null;
    }

    private static String sha256(File f) {
        try (java.io.InputStream in = new java.io.FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte x : md.digest()) sb.append(String.format("%02x", x));
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    // first mysql-connector*.jar in this folder, or in its sub-folders up to 'depth' levels down;
    // with onlyOurs, only the exact jar we hand in (same SHA-256) counts
    private File jarIn(File folder, int level, int depth, boolean onlyOurs) {
        File[] files = folder == null ? null : folder.listFiles();
        if (files == null) return null;
        for (File f : files) {
            String n = f.getName().toLowerCase();
            if (f.isFile() && n.startsWith("mysql-connector") && n.endsWith(".jar")
                    && (!onlyOurs || DRIVER_SHA256.equals(sha256(f)))) return f;
        }
        if (level >= depth) return null;
        for (File f : files) {
            if (f.isDirectory() && !f.getName().startsWith(".") && !f.getName().equals("node_modules")) {
                File j = jarIn(f, level + 1, depth, onlyOurs);
                if (j != null) return j;
            }
        }
        return null;
    }

    private Driver loadJar(File jar) {
        try {
            URLClassLoader loader = new URLClassLoader(new URL[] {jar.toURI().toURL()}, DataLayer.class.getClassLoader());
            Driver d = (Driver) Class.forName(DEFAULT_DRIVER, true, loader).getDeclaredConstructor().newInstance();
            try {
                JAR_PREFS.put("driverJar", jar.getAbsolutePath());   // remember it (and its hash) for next time
                JAR_PREFS.put("driverJarSha256", String.valueOf(sha256(jar)));
            } catch (Exception e) {
            }
            System.out.println("Using MySQL driver " + jar.getAbsolutePath());
            return d;
        } catch (Exception e) {
            System.out.println("Could not load " + jar.getName() + " -> " + e);
            return null;
        }
    }

    public void close() {
        try {
            if (conn != null) {
                conn.close();
            }
        } catch (SQLException sqle) {
            System.out.println("ERROR IN METHOD close() -> " + sqle);
        }
    }

    // =====================================================================
    // PASSWORD HASHING
    // =====================================================================

    private String newSalt() {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        return toHex(bytes);
    }

    private String hash(String salt, String plainPassword) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return toHex(md.digest((salt + plainPassword).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    // =====================================================================
    // HELPERS
    // =====================================================================

    private ArrayList<String[]> readTable(PreparedStatement ps) throws SQLException {
        ArrayList<String[]> table = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            ResultSetMetaData meta = rs.getMetaData();
            int columns = meta.getColumnCount();
            String[] headers = new String[columns];
            for (int c = 1; c <= columns; c++) {
                headers[c - 1] = meta.getColumnLabel(c);
            }
            table.add(headers);
            while (rs.next()) {
                String[] row = new String[columns];
                for (int c = 1; c <= columns; c++) {
                    String value = rs.getString(c);
                    if (value == null) {
                        value = "-";
                    } else if (value.matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}(\\.\\d+)?")) {
                        value = value.substring(0, 16);   // drop the seconds
                    }
                    row[c - 1] = value;
                }
                table.add(row);
            }
        }
        return table;
    }

    private String procedureResult(CallableStatement cs, int successIndex) throws SQLException {
        boolean ok = cs.getInt(successIndex) == 1;
        return (ok ? "SUCCESS: " : "NOT DONE: ") + cs.getString(successIndex + 1);
    }

    // =====================================================================
    // LOGIN AND ACCOUNTS
    // =====================================================================

    public String[] login(String username, String plainPassword) throws SQLException {
        String sql = "SELECT user_id, password_hash, password_salt, role, is_active "
                   + "FROM UserAccount WHERE username = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;                                       
                }
                String typedHash = hash(rs.getString("password_salt"), plainPassword);
                if (!MessageDigest.isEqual(typedHash.getBytes(StandardCharsets.US_ASCII),
                        rs.getString("password_hash").toLowerCase().getBytes(StandardCharsets.US_ASCII))) {
                    return null;                                      
                }
                if (rs.getInt("is_active") != 1) {
                    throw new SQLException("This account has been disabled.");
                }
                int userId = rs.getInt("user_id");
                String role = rs.getString("role");

                String table = DIRECTOR.equals(role) ? "Director" : COACH.equals(role) ? "Coach" : "Player";
                String idColumn = table.toLowerCase() + "_id";
                String profileSql = "SELECT " + idColumn + ", first_name, last_name FROM " + table
                                  + " WHERE user_id = ?";
                try (PreparedStatement ps2 = conn.prepareStatement(profileSql)) {
                    ps2.setInt(1, userId);
                    try (ResultSet rs2 = ps2.executeQuery()) {
                        if (!rs2.next()) {
                            throw new SQLException("Account " + username + " has no " + table + " profile.");
                        }
                        return new String[] {String.valueOf(userId), role, String.valueOf(rs2.getInt(1)),
                                rs2.getString("first_name") + " " + rs2.getString("last_name")};
                    }
                }
            }
        }
    }

    public boolean accountValueExists(String column, String value) throws SQLException {
        String col = column.equals("email") ? "email" : "username";     
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM UserAccount WHERE " + col + " = ?")) {
            ps.setString(1, value);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public boolean gamerTagExists(String gamerTag) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM Player WHERE gamer_tag = ?")) {
            ps.setString(1, gamerTag);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public int createAccount(String username, String plainPassword, String role, String email,
                             String firstName, String lastName,
                             String extra1, String extra2, String extra3) throws SQLException {
        String salt = newSalt();
        conn.setAutoCommit(false);
        try {
            int userId;
            String userSql = "INSERT INTO UserAccount (username, password_hash, password_salt, role, email) "
                           + "VALUES (?, ?, ?, ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(userSql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, username);
                ps.setString(2, hash(salt, plainPassword));
                ps.setString(3, salt);
                ps.setString(4, role);
                ps.setString(5, email);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    keys.next();
                    userId = keys.getInt(1);
                }
            }

            String profileSql;
            if (DIRECTOR.equals(role)) {
                profileSql = "INSERT INTO Director (user_id, first_name, last_name, phone) VALUES (?, ?, ?, ?)";
            } else if (COACH.equals(role)) {
                profileSql = "INSERT INTO Coach (user_id, first_name, last_name, phone, years_experience) "
                           + "VALUES (?, ?, ?, ?, ?)";
            } else {
                profileSql = "INSERT INTO Player (user_id, first_name, last_name, gamer_tag, date_of_birth, country) "
                           + "VALUES (?, ?, ?, ?, ?, ?)";
            }
            try (PreparedStatement ps = conn.prepareStatement(profileSql)) {
                ps.setInt(1, userId);
                ps.setString(2, firstName);
                ps.setString(3, lastName);
                ps.setString(4, extra1);
                if (COACH.equals(role)) {
                    ps.setInt(5, Integer.parseInt(extra2));
                } else if (PLAYER.equals(role)) {
                    ps.setDate(5, java.sql.Date.valueOf(extra2));
                    ps.setString(6, extra3);
                }
                ps.executeUpdate();
            }
            conn.commit();
            return userId;
        } catch (SQLException | RuntimeException e) {
            conn.rollback();                         // neither row is saved
            throw e;
        } finally {
            conn.setAutoCommit(true);
        }
    }

    public boolean changePassword(int userId, String newPlainPassword) throws SQLException {
        String salt = newSalt();
        String sql = "UPDATE UserAccount SET password_salt = ?, password_hash = ? WHERE user_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, salt);
            ps.setString(2, hash(salt, newPlainPassword));
            ps.setInt(3, userId);
            return ps.executeUpdate() == 1;
        }
    }

    // =====================================================================
    // TOURNAMENTS (CRUD)
    // =====================================================================

    private final String TOURNAMENT_LIST =
            "SELECT t.tournament_id AS ID, t.tournament_name AS Tournament, g.game_name AS Game, "
          + "t.start_date AS Starts, t.end_date AS Ends, t.location AS Location, t.prize_pool AS `Prize (AED)`, "
          + "(SELECT COUNT(*) FROM TournamentRegistration r WHERE r.tournament_id = t.tournament_id) AS Teams, "
          + "t.max_teams AS `Max teams`, t.status AS Status "
          + "FROM Tournament t JOIN Game g USING (game_id) ";

    public ArrayList<String[]> listTournaments() throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(TOURNAMENT_LIST + "ORDER BY t.start_date")) {
            return readTable(ps);
        }
    }

    public ArrayList<String[]> searchTournaments(String text) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                TOURNAMENT_LIST + "WHERE t.tournament_name LIKE ? ORDER BY t.start_date")) {
            ps.setString(1, "%" + text + "%");
            return readTable(ps);
        }
    }

    public String[] getTournament(int id) throws SQLException {
        String sql = "SELECT tournament_name, start_date, end_date, location, prize_pool, max_teams, status "
                   + "FROM Tournament WHERE tournament_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                String[] t = new String[7];
                for (int c = 0; c < 7; c++) {
                    t[c] = rs.getString(c + 1);
                }
                return t;
            }
        }
    }

    public int addTournament(String name, int gameId, int directorId, String start, String end,
                             String location, BigDecimal prize, int maxTeams) throws SQLException {
        String sql = "INSERT INTO Tournament (tournament_name, game_id, director_id, start_date, end_date, "
                   + "location, prize_pool, max_teams, status) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'UPCOMING')";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name);
            ps.setInt(2, gameId);
            ps.setInt(3, directorId);
            ps.setDate(4, java.sql.Date.valueOf(start));
            ps.setDate(5, java.sql.Date.valueOf(end));
            ps.setString(6, location);
            ps.setBigDecimal(7, prize);
            ps.setInt(8, maxTeams);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                keys.next();
                return keys.getInt(1);
            }
        }
    }

    public boolean updateTournament(int id, String name, String start, String end, String location,
                                    BigDecimal prize, int maxTeams, String status) throws SQLException {
        String sql = "UPDATE Tournament SET tournament_name = ?, start_date = ?, end_date = ?, location = ?, "
                   + "prize_pool = ?, max_teams = ?, status = ? WHERE tournament_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setDate(2, java.sql.Date.valueOf(start));
            ps.setDate(3, java.sql.Date.valueOf(end));
            ps.setString(4, location);
            ps.setBigDecimal(5, prize);
            ps.setInt(6, maxTeams);
            ps.setString(7, status);
            ps.setInt(8, id);
            return ps.executeUpdate() == 1;
        }
    }

   public boolean deleteTournament(int id) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM Tournament WHERE tournament_id = ?")) {
            ps.setInt(1, id);
            return ps.executeUpdate() == 1;
        }
    }

    public ArrayList<String[]> listGames() throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT game_id AS ID, game_name AS Game, genre AS Genre, players_per_team AS `Players/team` "
              + "FROM Game ORDER BY game_id")) {
            return readTable(ps);
        }
    }

    public String registerTeam(int tournamentId, int teamId) throws SQLException {
        try (CallableStatement cs = conn.prepareCall("{CALL sp_RegisterTeamForTournament(?, ?, ?, ?)}")) {
            cs.setInt(1, tournamentId);
            cs.setInt(2, teamId);
            cs.registerOutParameter(3, Types.TINYINT);
            cs.registerOutParameter(4, Types.VARCHAR);
            cs.execute();
            return procedureResult(cs, 3);
        }
    }

    // =====================================================================
    // TEAMS AND ROOSTERS
    // =====================================================================

    private final String TEAM_LIST =
            "SELECT t.team_id AS ID, t.team_name AS Team, g.game_name AS Game, "
          + "CONCAT(c.first_name, ' ', c.last_name) AS Coach, t.region AS Region, "
          + "(SELECT COUNT(*) FROM TeamMembership m WHERE m.team_id = t.team_id AND m.leave_date IS NULL) AS Players "
          + "FROM Team t JOIN Game g USING (game_id) JOIN Coach c USING (coach_id) ";

    public ArrayList<String[]> listTeams() throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(TEAM_LIST + "ORDER BY t.team_id")) {
            return readTable(ps);
        }
    }

    public ArrayList<String[]> teamsOfCoach(int coachId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(TEAM_LIST + "WHERE t.coach_id = ? ORDER BY t.team_id")) {
            ps.setInt(1, coachId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> searchTeams(String text) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(TEAM_LIST + "WHERE t.team_name LIKE ? ORDER BY t.team_name")) {
            ps.setString(1, "%" + text + "%");
            return readTable(ps);
        }
    }

    public boolean coachOwnsTeam(int coachId, int teamId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM Team WHERE team_id = ? AND coach_id = ?")) {
            ps.setInt(1, teamId);
            ps.setInt(2, coachId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public ArrayList<String[]> playersNotOnTeam(int teamId) throws SQLException {
        String sql = "SELECT p.player_id AS ID, p.gamer_tag AS `Gamer tag`, "
                   + "CONCAT(p.first_name, ' ', p.last_name) AS Name, p.country AS Country, "
                   + "(SELECT COUNT(*) FROM TeamMembership m2 WHERE m2.player_id = p.player_id "
                   + "  AND m2.leave_date IS NULL) AS `Current teams` "
                   + "FROM Player p WHERE p.player_id NOT IN "
                   + "(SELECT m.player_id FROM TeamMembership m WHERE m.team_id = ? AND m.leave_date IS NULL) "
                   + "ORDER BY `Current teams`, p.player_id";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, teamId);
            return readTable(ps);
        }
    }

    public String addPlayerToTeam(int teamId, int playerId, String role) throws SQLException {
        try (CallableStatement cs = conn.prepareCall("{CALL sp_AddPlayerToTeam(?, ?, ?, ?, ?)}")) {
            cs.setInt(1, teamId);
            cs.setInt(2, playerId);
            cs.setString(3, role);
            cs.registerOutParameter(4, Types.TINYINT);
            cs.registerOutParameter(5, Types.VARCHAR);
            cs.execute();
            return procedureResult(cs, 4);
        }
    }

    public boolean removePlayerFromTeam(int teamId, int playerId) throws SQLException {
        String sql = "UPDATE TeamMembership SET leave_date = CURRENT_DATE "
                   + "WHERE team_id = ? AND player_id = ? AND leave_date IS NULL";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, teamId);
            ps.setInt(2, playerId);
            return ps.executeUpdate() == 1;
        }
    }

    // =====================================================================
    // MATCHES
    // =====================================================================

    public ArrayList<String[]> scheduledMatches() throws SQLException {
        String sql = "SELECT match_id AS ID, tournament_name AS Tournament, round_name AS Round, "
                   + "scheduled_at AS `Date/time`, home_team AS Home, away_team AS Away "
                   + "FROM vw_MatchSchedule WHERE status = 'SCHEDULED' ORDER BY scheduled_at";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            return readTable(ps);
        }
    }

    private boolean isRegistered(int tournamentId, int teamId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT 1 FROM TournamentRegistration WHERE tournament_id = ? AND team_id = ?")) {
            ps.setInt(1, tournamentId);
            ps.setInt(2, teamId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public int scheduleMatch(int tournamentId, int homeTeamId, int awayTeamId, String round,
                             String dateTime, String venue) throws SQLException {
        if (homeTeamId == awayTeamId) {
            throw new SQLException("A team cannot play against itself.");
        }
        if (!isRegistered(tournamentId, homeTeamId) || !isRegistered(tournamentId, awayTeamId)) {
            throw new SQLException("Both teams must be registered in this tournament.");
        }
        String sql = "INSERT INTO TournamentMatch (tournament_id, home_team_id, away_team_id, round_name, "
                   + "scheduled_at, venue) VALUES (?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, tournamentId);
            ps.setInt(2, homeTeamId);
            ps.setInt(3, awayTeamId);
            ps.setString(4, round);
            ps.setString(5, dateTime + ":00");      // text, so no time-zone shift
            ps.setString(6, venue);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                keys.next();
                return keys.getInt(1);
            }
        }
    }

    public String recordMatchResult(int matchId, int homeScore, int awayScore) throws SQLException {
        try (CallableStatement cs = conn.prepareCall("{CALL sp_RecordMatchResult(?, ?, ?, ?, ?)}")) {
            cs.setInt(1, matchId);
            cs.setInt(2, homeScore);
            cs.setInt(3, awayScore);
            cs.registerOutParameter(4, Types.TINYINT);
            cs.registerOutParameter(5, Types.VARCHAR);
            cs.execute();
            return procedureResult(cs, 4);
        }
    }

    // =====================================================================
    // PLAYERS (a player only sees their own data)
    // =====================================================================

    public ArrayList<String[]> playerProfile(int playerId) throws SQLException {
        String sql = "SELECT p.gamer_tag AS `Gamer tag`, p.first_name AS `First name`, p.last_name AS `Last name`, "
                   + "p.date_of_birth AS Born, p.country AS Country, u.email AS Email, u.username AS Username "
                   + "FROM Player p JOIN UserAccount u USING (user_id) WHERE p.player_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, playerId);
            return readTable(ps);
        }
    }

    public void updatePlayerContact(int playerId, int userId, String email, String country) throws SQLException {
        conn.setAutoCommit(false);
        try (PreparedStatement ps1 = conn.prepareStatement("UPDATE UserAccount SET email = ? WHERE user_id = ?");
             PreparedStatement ps2 = conn.prepareStatement("UPDATE Player SET country = ? WHERE player_id = ?")) {
            ps1.setString(1, email);
            ps1.setInt(2, userId);
            ps1.executeUpdate();
            ps2.setString(1, country);
            ps2.setInt(2, playerId);
            ps2.executeUpdate();
            conn.commit();
        } catch (SQLException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(true);
        }
    }

    public ArrayList<String[]> playerTeams(int playerId) throws SQLException {
        String sql = "SELECT t.team_id AS `Team ID`, t.team_name AS Team, g.game_name AS Game, m.team_role AS Role, "
                   + "m.join_date AS Joined, COALESCE(m.leave_date, 'current') AS `Left` "
                   + "FROM TeamMembership m JOIN Team t USING (team_id) "
                   + "JOIN Game g USING (game_id) WHERE m.player_id = ? "
                   + "ORDER BY m.leave_date IS NULL DESC, m.join_date DESC";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, playerId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> playerMatches(int playerId) throws SQLException {
        String sql = "SELECT s.match_id AS `Match ID`, s.scheduled_at AS `Date/time`, s.tournament_name AS Tournament, "
                   + "s.round_name AS Round, s.home_team AS Home, s.away_team AS Away, "
                   + "CONCAT(COALESCE(s.home_score, '-'), ' : ', COALESCE(s.away_score, '-')) AS Score, "
                   + "COALESCE(s.winner, '') AS Winner, s.status AS Status "
                   + "FROM vw_MatchSchedule s WHERE s.home_team_id IN "
                   + "  (SELECT team_id FROM TeamMembership WHERE player_id = ? AND leave_date IS NULL) "
                   + "OR s.away_team_id IN "
                   + "  (SELECT team_id FROM TeamMembership WHERE player_id = ? AND leave_date IS NULL) "
                   + "ORDER BY s.scheduled_at";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, playerId);
            ps.setInt(2, playerId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> playerStatsPerMatch(int playerId) throws SQLException {
        String sql = "SELECT x.match_id AS `Match ID`, s.scheduled_at AS Date, s.tournament_name AS Tournament, "
                   + "CONCAT(s.home_team, ' vs ', s.away_team) AS `Match`, "
                   + "x.kills AS Kills, x.deaths AS Deaths, x.assists AS Assists "
                   + "FROM PlayerMatchStat x JOIN vw_MatchSchedule s USING (match_id) "
                   + "WHERE x.player_id = ? ORDER BY s.scheduled_at";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, playerId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> searchPlayers(String text) throws SQLException {
        String sql = "SELECT player_id AS ID, gamer_tag AS `Gamer tag`, CONCAT(first_name, ' ', last_name) AS Name, "
                   + "country AS Country FROM Player "
                   + "WHERE gamer_tag LIKE ? OR first_name LIKE ? OR last_name LIKE ? ORDER BY gamer_tag";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            String pattern = "%" + text + "%";
            ps.setString(1, pattern);
            ps.setString(2, pattern);
            ps.setString(3, pattern);
            return readTable(ps);
        }
    }

    // =====================================================================
    // SEARCH AND CONNECTIONS 
    // =====================================================================

    public ArrayList<String[]> pickList(String kind) throws SQLException {
        String sql;
        switch (kind) {
            case "TEAM":
                sql = "SELECT t.team_id, CONCAT(t.team_name, '  (', g.game_name, ')') FROM Team t "
                    + "JOIN Game g USING (game_id) ORDER BY t.team_name";
                break;
            case "PLAYER":
                sql = "SELECT player_id, CONCAT(gamer_tag, '  -  ', first_name, ' ', last_name) FROM Player "
                    + "ORDER BY gamer_tag";
                break;
            case "TOURNAMENT":
                sql = "SELECT tournament_id, CONCAT(tournament_name, '  (', status, ')') FROM Tournament "
                    + "ORDER BY start_date";
                break;
            case "MATCH":
                sql = "SELECT match_id, CONCAT(home_team, ' vs ', away_team, '  -  ', tournament_name, "
                    + "'  (', status, ')') FROM vw_MatchSchedule ORDER BY scheduled_at";
                break;
            case "GAME":
                sql = "SELECT game_id, game_name FROM Game ORDER BY game_id";
                break;
            case "COACH":
                sql = "SELECT c.coach_id, CONCAT(c.first_name, ' ', c.last_name, '  (', "
                    + "(SELECT COUNT(*) FROM Team t WHERE t.coach_id = c.coach_id), ' teams)') "
                    + "FROM Coach c ORDER BY c.first_name, c.last_name";
                break;
            default:
                throw new IllegalArgumentException("Unknown list: " + kind);
        }
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ArrayList<String[]> rows = readTable(ps);
            rows.remove(0);                                   
            return rows;
        }
    }
    public ArrayList<String[]> findTeams(String text, int gameId) throws SQLException {
        String sql = "SELECT t.team_id AS ID, t.team_name AS Team, g.game_name AS Game, "
                   + "CONCAT(c.first_name, ' ', c.last_name) AS Coach, t.region AS Region, "
                   + "(SELECT GROUP_CONCAT(p.gamer_tag ORDER BY p.gamer_tag SEPARATOR ', ') "
                   + "   FROM TeamMembership m JOIN Player p USING (player_id) "
                   + "  WHERE m.team_id = t.team_id AND m.leave_date IS NULL) AS `Current players`, "
                   + "(SELECT GROUP_CONCAT(tr.tournament_name ORDER BY tr.start_date SEPARATOR ', ') "
                   + "   FROM TournamentRegistration r JOIN Tournament tr USING (tournament_id) "
                   + "  WHERE r.team_id = t.team_id) AS Tournaments "
                   + "FROM Team t JOIN Game g USING (game_id) JOIN Coach c USING (coach_id) "
                   + "WHERE t.team_name LIKE ? AND (? = 0 OR t.game_id = ?) ORDER BY t.team_name";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + text + "%");
            ps.setInt(2, gameId);
            ps.setInt(3, gameId);
            return readTable(ps);
        }
    }

    private final String PLAYER_WITH_TEAMS =
            "SELECT p.player_id AS ID, p.gamer_tag AS `Gamer tag`, CONCAT(p.first_name, ' ', p.last_name) AS Name, "
          + "p.country AS Country, "
          + "(SELECT GROUP_CONCAT(t.team_name ORDER BY t.team_name SEPARATOR ', ') "
          + "   FROM TeamMembership m JOIN Team t USING (team_id) "
          + "  WHERE m.player_id = p.player_id AND m.leave_date IS NULL) AS `Current teams`, "
          + "(SELECT GROUP_CONCAT(DISTINCT g.game_name ORDER BY g.game_name SEPARATOR ', ') "
          + "   FROM TeamMembership m JOIN Team t USING (team_id) JOIN Game g USING (game_id) "
          + "  WHERE m.player_id = p.player_id) AS `Games played`, "
          + "(SELECT COUNT(*) FROM TeamMembership m WHERE m.player_id = p.player_id "
          + "  AND m.leave_date IS NOT NULL) AS `Past teams` "
          + "FROM Player p ";

    private final String NAME_MATCHES = "(p.gamer_tag LIKE ? OR p.first_name LIKE ? OR p.last_name LIKE ?) ";

    private final String IS_FREE_AGENT =
            "NOT EXISTS (SELECT 1 FROM TeamMembership f WHERE f.player_id = p.player_id AND f.leave_date IS NULL) ";

    public ArrayList<String[]> findPlayers(String text, int gameId, boolean freeAgentsOnly) throws SQLException {
        String sql = PLAYER_WITH_TEAMS + "WHERE " + NAME_MATCHES
                   + "AND (? = 0 OR EXISTS (SELECT 1 FROM TeamMembership m JOIN Team t USING (team_id) "
                   + "     WHERE m.player_id = p.player_id AND t.game_id = ?)) "
                   + (freeAgentsOnly ? "AND " + IS_FREE_AGENT : "")
                   + "ORDER BY p.gamer_tag";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            String pattern = "%" + text + "%";
            ps.setString(1, pattern);
            ps.setString(2, pattern);
            ps.setString(3, pattern);
            ps.setInt(4, gameId);
            ps.setInt(5, gameId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> availablePlayersForCoach(int coachId, String text, boolean freeAgentsOnly)
            throws SQLException {
        String sql = PLAYER_WITH_TEAMS + "WHERE " + NAME_MATCHES
                   + "AND NOT EXISTS (SELECT 1 FROM TeamMembership m JOIN Team t USING (team_id) "
                   + "     WHERE m.player_id = p.player_id AND m.leave_date IS NULL AND t.coach_id = ?) "
                   + (freeAgentsOnly ? "AND " + IS_FREE_AGENT : "")
                   + "ORDER BY " + IS_FREE_AGENT + "DESC, p.gamer_tag";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            String pattern = "%" + text + "%";
            ps.setString(1, pattern);
            ps.setString(2, pattern);
            ps.setString(3, pattern);
            ps.setInt(4, coachId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> otherTeamsForPlayer(int playerId) throws SQLException {
        String sql = "SELECT t.team_id AS ID, t.team_name AS Team, g.game_name AS Game, "
                   + "CONCAT(c.first_name, ' ', c.last_name) AS Coach, "
                   + "COALESCE((SELECT j.status FROM JoinRequest j WHERE j.team_id = t.team_id AND j.player_id = ? "
                   + "  ORDER BY j.requested_at DESC LIMIT 1), '-') AS `My request`, "
                   + "GREATEST(g.players_per_team + 2 - COUNT(m.player_id), 0) AS `Free places`, "
                   + "CASE WHEN EXISTS (SELECT 1 FROM TeamMembership mm JOIN Team tt USING (team_id) "
                   + "  WHERE mm.player_id = ? AND mm.leave_date IS NULL AND tt.game_id = t.game_id) "
                   + "  THEN 'Yes' ELSE 'No' END AS `Same game as my team`, "
                   + "COUNT(m.player_id) AS Players, t.region AS Region, "
                   + "(SELECT GROUP_CONCAT(tr.tournament_name ORDER BY tr.start_date SEPARATOR ', ') "
                   + "   FROM TournamentRegistration r JOIN Tournament tr USING (tournament_id) "
                   + "  WHERE r.team_id = t.team_id) AS Tournaments "
                   + "FROM Team t JOIN Game g USING (game_id) JOIN Coach c USING (coach_id) "
                   + "LEFT JOIN (SELECT team_id, player_id FROM TeamMembership WHERE leave_date IS NULL) m USING (team_id) "
                   + "WHERE t.team_id NOT IN (SELECT team_id FROM TeamMembership WHERE player_id = ? "
                   + "  AND leave_date IS NULL) "
                   + "GROUP BY t.team_id, t.team_name, g.game_name, c.first_name, c.last_name, t.region, "
                   + "g.players_per_team, t.game_id "
                   + "ORDER BY `Same game as my team` DESC, t.team_name";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, playerId);
            ps.setInt(2, playerId);
            ps.setInt(3, playerId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> teammates(int playerId) throws SQLException {
        String sql = "SELECT p.player_id AS `Player ID`, t.team_name AS Team, p.gamer_tag AS `Gamer tag`, "
                   + "CONCAT(p.first_name, ' ', p.last_name) AS Name, m.team_role AS Role, p.country AS Country, "
                   + "m.join_date AS Joined "
                   + "FROM TeamMembership m JOIN Player p USING (player_id) JOIN Team t USING (team_id) "
                   + "WHERE m.leave_date IS NULL AND m.player_id <> ? "
                   + "  AND m.team_id IN (SELECT team_id FROM TeamMembership WHERE player_id = ? AND leave_date IS NULL) "
                   + "ORDER BY t.team_name, FIELD(m.team_role, 'CAPTAIN', 'STARTER', 'SUBSTITUTE'), p.gamer_tag";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, playerId);
            ps.setInt(2, playerId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> playerTournaments(int playerId) throws SQLException {
        String sql = "SELECT tr.tournament_id AS `Tournament ID`, tr.tournament_name AS Tournament, "
                   + "t.team_name AS `With team`, tr.start_date AS Starts, "
                   + "tr.status AS Status, "
                   + "(SELECT COUNT(*) FROM PlayerMatchStat s JOIN TournamentMatch x USING (match_id) "
                   + "  WHERE s.player_id = m.player_id AND x.tournament_id = tr.tournament_id) AS `Matches I played` "
                   + "FROM TeamMembership m "
                   + "JOIN TournamentRegistration r USING (team_id) "
                   + "JOIN Tournament tr USING (tournament_id) "
                   + "JOIN Team t USING (team_id) "
                   + "WHERE m.player_id = ? AND tr.end_date >= m.join_date "
                   + "  AND (m.leave_date IS NULL OR tr.start_date <= m.leave_date) "
                   + "ORDER BY tr.start_date";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, playerId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> teamPlayers(int teamId) throws SQLException {
        String sql = "SELECT p.player_id AS `Player ID`, p.gamer_tag AS `Gamer tag`, "
                   + "CONCAT(p.first_name, ' ', p.last_name) AS Name, m.team_role AS Role, "
                   + "m.join_date AS Joined, COALESCE(m.leave_date, 'current') AS `Left`, "
                   + "(SELECT GROUP_CONCAT(t2.team_name SEPARATOR ', ') FROM TeamMembership m2 "
                   + "   JOIN Team t2 USING (team_id) "
                   + "  WHERE m2.player_id = p.player_id AND m2.team_id <> m.team_id AND m2.leave_date IS NULL) "
                   + "  AS `Also plays for` "
                   + "FROM TeamMembership m JOIN Player p USING (player_id) "
                   + "WHERE m.team_id = ? "
                   + "ORDER BY m.leave_date IS NULL DESC, FIELD(m.team_role, 'CAPTAIN', 'STARTER', 'SUBSTITUTE'), "
                   + "p.gamer_tag";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, teamId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> teamTournaments(int teamId) throws SQLException {
        String sql = "SELECT s.tournament_id AS `Tournament ID`, s.tournament_name AS Tournament, "
                   + "tr.start_date AS Starts, tr.status AS Status, "
                   + "r.seed_number AS Seed, s.played AS Played, s.wins AS Won, s.losses AS Lost, s.points AS Points "
                   + "FROM vw_TournamentStandings s "
                   + "JOIN Tournament tr USING (tournament_id) "
                   + "JOIN TournamentRegistration r USING (tournament_id, team_id) "
                   + "WHERE s.team_id = ? ORDER BY tr.start_date";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, teamId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> tournamentTeams(int tournamentId) throws SQLException {
        String sql = "SELECT t.team_id AS `Team ID`, r.seed_number AS Seed, t.team_name AS Team, "
                   + "CONCAT(c.first_name, ' ', c.last_name) AS Coach, "
                   + "(SELECT COUNT(*) FROM TeamMembership m WHERE m.team_id = t.team_id AND m.leave_date IS NULL) "
                   + "  AS Players, s.played AS Played, s.wins AS Won, s.losses AS Lost, s.points AS Points "
                   + "FROM TournamentRegistration r JOIN Team t USING (team_id) "
                   + "JOIN Coach c USING (coach_id) "
                   + "JOIN vw_TournamentStandings s USING (tournament_id, team_id) "
                   + "WHERE r.tournament_id = ? ORDER BY s.points DESC, r.seed_number";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tournamentId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> tournamentPlayers(int tournamentId) throws SQLException {
        String sql = "SELECT p.player_id AS `Player ID`, t.team_name AS Team, p.gamer_tag AS `Gamer tag`, "
                   + "CONCAT(p.first_name, ' ', p.last_name) AS Name, m.team_role AS Role, p.country AS Country, "
                   + "(SELECT COUNT(*) FROM PlayerMatchStat s JOIN TournamentMatch x USING (match_id) "
                   + "  WHERE s.player_id = p.player_id AND x.tournament_id = r.tournament_id) AS `Matches played` "
                   + "FROM TournamentRegistration r "
                   + "JOIN Team t USING (team_id) "
                   + "JOIN TeamMembership m USING (team_id) "
                   + "JOIN Player p USING (player_id) "
                   + "WHERE r.tournament_id = ? AND m.leave_date IS NULL "
                   + "ORDER BY t.team_name, FIELD(m.team_role, 'CAPTAIN', 'STARTER', 'SUBSTITUTE'), p.gamer_tag";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tournamentId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> matchPlayers(int matchId) throws SQLException {
        String sql = "SELECT p.player_id AS `Player ID`, t.team_name AS Team, p.gamer_tag AS `Gamer tag`, "
                   + "CONCAT(p.first_name, ' ', p.last_name) AS Name, s.kills AS Kills, s.deaths AS Deaths, "
                   + "s.assists AS Assists "
                   + "FROM PlayerMatchStat s "
                   + "JOIN TournamentMatch x USING (match_id) "
                   + "JOIN Player p USING (player_id) "
                   + "JOIN TeamMembership m USING (player_id) "
                   + "JOIN Team t USING (team_id) "
                   + "WHERE s.match_id = ? AND m.team_id IN (x.home_team_id, x.away_team_id) ORDER BY t.team_name, s.kills DESC";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, matchId);
            return readTable(ps);
        }
    }

    // =====================================================================
    // THE 5 REPORTS (each reads a view from esports_tms.sql; 0 = all)
    // =====================================================================

    public ArrayList<String[]> reportStandings(int tournamentId) throws SQLException {
        String sql = "SELECT team_id AS `Team ID`, tournament_name AS Tournament, team_name AS Team, played AS Played, "
                   + "wins AS Won, losses AS Lost, score_for AS Scored, score_against AS `Let in`, "
                   + "score_diff AS `Score difference`, points AS Points "
                   + "FROM vw_TournamentStandings WHERE (? = 0 OR tournament_id = ?) "
                   + "ORDER BY tournament_id, points DESC, score_diff DESC, team_name";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tournamentId);
            ps.setInt(2, tournamentId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> reportSchedule(int tournamentId) throws SQLException {
        String sql = "SELECT match_id AS ID, tournament_name AS Tournament, round_name AS Round, "
                   + "scheduled_at AS `Date/time`, home_team AS Home, away_team AS Away, "
                   + "CONCAT(COALESCE(home_score, '-'), ' : ', COALESCE(away_score, '-')) AS Score, "
                   + "COALESCE(winner, '') AS Winner, status AS Status "
                   + "FROM vw_MatchSchedule WHERE (? = 0 OR tournament_id = ?) ORDER BY scheduled_at";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tournamentId);
            ps.setInt(2, tournamentId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> reportRegistrations(int tournamentId) throws SQLException {
        String sql = "SELECT team_id AS `Team ID`, tournament_name AS Tournament, game_name AS Game, "
                   + "tournament_status AS Status, seed_number AS Seed, team_name AS Team, coach_name AS Coach, "
                   + "registration_date AS Registered "
                   + "FROM vw_TournamentRegistrations WHERE (? = 0 OR tournament_id = ?) "
                   + "ORDER BY tournament_id, seed_number";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tournamentId);
            ps.setInt(2, tournamentId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> reportRosters(int teamId) throws SQLException {
        String sql = "SELECT team_name AS Team, game_name AS Game, coach_name AS Coach, player_id AS `Player ID`, "
                   + "gamer_tag AS `Gamer tag`, player_name AS Name, team_role AS Role, join_date AS Joined "
                   + "FROM vw_TeamRoster WHERE (? = 0 OR team_id = ?) "
                   + "ORDER BY team_id, FIELD(team_role, 'CAPTAIN', 'STARTER', 'SUBSTITUTE'), gamer_tag";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, teamId);
            ps.setInt(2, teamId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> reportPlayerStatistics(int topN) throws SQLException {
        String sql = "SELECT player_id AS `Player ID`, gamer_tag AS `Gamer tag`, player_name AS Name, "
                   + "matches_played AS Matches, total_kills AS Kills, total_deaths AS Deaths, "
                   + "total_assists AS Assists, kd_ratio AS `Kills per death` "
                   + "FROM vw_PlayerStatistics WHERE matches_played > 0 "
                   + "ORDER BY kd_ratio DESC, total_kills DESC LIMIT ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, topN);
            return readTable(ps);
        }
    }

    // =====================================================================
    // HOME PAGE NUMBERS, CHART DATA, SEARCH, DETAILS AND UNDO
    // =====================================================================

    private String one(String sql, int... params) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setInt(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                String v = rs.next() ? rs.getString(1) : null;
                return v == null ? "0" : v;
            }
        }
    }

    public String[] homeNumbers(String role, int profileId) throws SQLException {
        String myTeamIds = "SELECT team_id FROM Team WHERE coach_id = ?";
        String playerTeamIds = "SELECT team_id FROM TeamMembership WHERE player_id = ? AND leave_date IS NULL";
        String nextMatch = "SELECT CONCAT(scheduled_at, '|', home_team, ' vs ', away_team) FROM vw_MatchSchedule "
                         + "WHERE status = 'SCHEDULED' AND (home_team_id IN (%s) OR away_team_id IN (%s)) "
                         + "ORDER BY scheduled_at LIMIT 1";
        if (DIRECTOR.equals(role)) {
            return new String[] {
                one("SELECT COUNT(*) FROM Tournament WHERE status = 'ONGOING'"),
                one("SELECT COUNT(*) FROM Tournament WHERE status = 'UPCOMING'"),
                one("SELECT COUNT(*) FROM TournamentMatch WHERE status = 'SCHEDULED'"),
                one("SELECT MIN(scheduled_at) FROM TournamentMatch WHERE status = 'SCHEDULED'"),
                one("SELECT COUNT(*) FROM Team"),
                one("SELECT COUNT(DISTINCT game_id) FROM Team"),
                one("SELECT COUNT(*) FROM Player"),
                one("SELECT COUNT(*) FROM Player p WHERE NOT EXISTS (SELECT 1 FROM TeamMembership m "
                  + "WHERE m.player_id = p.player_id AND m.leave_date IS NULL)"),
            };
        } else if (COACH.equals(role)) {
            return new String[] {
                one("SELECT COUNT(*) FROM Team WHERE coach_id = ?", profileId),
                one("SELECT COUNT(DISTINCT player_id) FROM TeamMembership WHERE leave_date IS NULL AND team_id IN ("
                  + myTeamIds + ")", profileId),
                one("SELECT COUNT(DISTINCT tournament_id) FROM TournamentRegistration WHERE team_id IN ("
                  + myTeamIds + ")", profileId),
                one("SELECT COUNT(DISTINCT r.tournament_id) FROM TournamentRegistration r JOIN Tournament t "
                  + "USING (tournament_id) WHERE t.status = 'UPCOMING' AND r.team_id IN ("
                  + myTeamIds + ")", profileId),
                one(String.format(nextMatch, myTeamIds, myTeamIds), profileId, profileId),
                one("SELECT COUNT(*) FROM JoinRequest WHERE status = 'PENDING' AND team_id IN ("
                  + myTeamIds + ")", profileId),
            };
        } else {
            return new String[] {
                one("SELECT COUNT(*) FROM TeamMembership WHERE player_id = ? AND leave_date IS NULL", profileId),
                one("SELECT COUNT(*) FROM PlayerMatchStat WHERE player_id = ?", profileId),
                one("SELECT kd_ratio FROM vw_PlayerStatistics WHERE player_id = ?", profileId),
                one(String.format(nextMatch, playerTeamIds, playerTeamIds), profileId, profileId),
            };
        }
    }

    public ArrayList<String[]> homeChart(String role, int profileId) throws SQLException {
        String sql;
        if (DIRECTOR.equals(role)) {
            sql = "SELECT team_name, points, tournament_name FROM vw_TournamentStandings WHERE tournament_id = "
                + "(SELECT tournament_id FROM Tournament WHERE status IN ('ONGOING', 'COMPLETED') "
                + " ORDER BY status = 'ONGOING' DESC, start_date DESC LIMIT 1) "
                + "ORDER BY points DESC, score_diff DESC, team_name";
        } else if (COACH.equals(role)) {
            sql = "SELECT gamer_tag, kd_ratio, '' FROM vw_PlayerStatistics WHERE matches_played > 0 AND player_id IN "
                + "(SELECT m.player_id FROM TeamMembership m JOIN Team t USING (team_id) "
                + " WHERE t.coach_id = ? AND m.leave_date IS NULL) ORDER BY kd_ratio DESC LIMIT 5";
        } else {
            sql = "SELECT * FROM (SELECT CONCAT(s.home_team, ' vs ', s.away_team), x.kills, s.scheduled_at "
                + "FROM PlayerMatchStat x JOIN vw_MatchSchedule s USING (match_id) "
                + "WHERE x.player_id = ? ORDER BY s.scheduled_at DESC LIMIT 5) last5 ORDER BY 3";
        }
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            if (!DIRECTOR.equals(role)) {
                ps.setInt(1, profileId);
            }
            ArrayList<String[]> rows = readTable(ps);
            rows.remove(0);
            return rows;
        }
    }

    public ArrayList<String[]> upcomingMatches(int coachId) throws SQLException {
        String sql = "SELECT match_id AS `Match ID`, scheduled_at AS `Date/time`, home_team AS Home, "
                   + "away_team AS Away, round_name AS Round, tournament_name AS Tournament "
                   + "FROM vw_MatchSchedule WHERE status = 'SCHEDULED' AND (? = 0 OR home_team_id IN "
                   + "(SELECT team_id FROM Team WHERE coach_id = ?) OR away_team_id IN "
                   + "(SELECT team_id FROM Team WHERE coach_id = ?)) ORDER BY scheduled_at";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, coachId);
            ps.setInt(2, coachId);
            ps.setInt(3, coachId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> recentResults(int limit) throws SQLException {
        String sql = "SELECT match_id AS `Match ID`, scheduled_at AS `Date/time`, home_team AS Home, "
                   + "CONCAT(home_score, ' : ', away_score) AS Score, away_team AS Away, winner AS Winner, "
                   + "tournament_name AS Tournament "
                   + "FROM vw_MatchSchedule WHERE status = 'COMPLETED' ORDER BY scheduled_at DESC LIMIT ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> teamMatches(int teamId) throws SQLException {
        String sql = "SELECT match_id AS `Match ID`, scheduled_at AS `Date/time`, tournament_name AS Tournament, "
                   + "home_team AS Home, CONCAT(COALESCE(home_score, '-'), ' : ', COALESCE(away_score, '-')) AS Score, "
                   + "away_team AS Away, status AS Status "
                   + "FROM vw_MatchSchedule WHERE home_team_id = ? OR away_team_id = ? ORDER BY scheduled_at";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, teamId);
            ps.setInt(2, teamId);
            return readTable(ps);
        }
    }

    public ArrayList<String[]> searchEverything(String text) throws SQLException {
        String sql = "SELECT 'Team' AS Type, t.team_id AS ID, t.team_name AS Name, "
                   + "CONCAT(g.game_name, ' team from ', t.region) AS About "
                   + "FROM Team t JOIN Game g USING (game_id) "
                   + "WHERE t.team_name LIKE ? OR g.game_name LIKE ? OR SOUNDEX(t.team_name) = SOUNDEX(?) "
                   + "UNION ALL "
                   + "SELECT 'Player', p.player_id, p.gamer_tag, CONCAT(p.first_name, ' ', p.last_name, ', ', p.country) "
                   + "FROM Player p WHERE p.gamer_tag LIKE ? OR CONCAT(p.first_name, ' ', p.last_name) LIKE ? "
                   + "OR SOUNDEX(p.gamer_tag) = SOUNDEX(?) OR SOUNDEX(p.first_name) = SOUNDEX(?) "
                   + "OR SOUNDEX(p.last_name) = SOUNDEX(?) "
                   + "UNION ALL "
                   + "SELECT 'Tournament', tr.tournament_id, tr.tournament_name, CONCAT(g.game_name, ', ', tr.location) "
                   + "FROM Tournament tr JOIN Game g USING (game_id) "
                   + "WHERE tr.tournament_name LIKE ? OR g.game_name LIKE ? OR tr.location LIKE ? "
                   + "ORDER BY Type DESC, Name";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            String like = "%" + text + "%";
            String[] values = {like, like, text, like, like, text, text, text, like, like, like};
            for (int i = 0; i < values.length; i++) {
                ps.setString(i + 1, values[i]);
            }
            return readTable(ps);
        }
    }

    public String[] describe(String type, int id) throws SQLException {
        String sql;
        switch (type) {
            case "TEAM":
                sql = "SELECT t.team_name, g.game_name, t.region, CONCAT(c.first_name, ' ', c.last_name), "
                    + "(SELECT COUNT(*) FROM TeamMembership m WHERE m.team_id = t.team_id AND m.leave_date IS NULL) "
                    + "FROM Team t JOIN Game g USING (game_id) JOIN Coach c USING (coach_id) "
                    + "WHERE t.team_id = ?";
                break;
            case "PLAYER":
                sql = "SELECT p.gamer_tag, CONCAT(p.first_name, ' ', p.last_name), p.country, "
                    + "(SELECT COUNT(*) FROM TeamMembership m WHERE m.player_id = p.player_id AND m.leave_date IS NULL) "
                    + "FROM Player p WHERE p.player_id = ?";
                break;
            case "TOURNAMENT":
                sql = "SELECT t.tournament_name, g.game_name, t.location, t.start_date, t.end_date, t.status "
                    + "FROM Tournament t JOIN Game g USING (game_id) WHERE t.tournament_id = ?";
                break;
            case "MATCH":
                sql = "SELECT home_team, away_team, round_name, tournament_name, scheduled_at, status, "
                    + "home_score, away_score FROM vw_MatchSchedule WHERE match_id = ?";
                break;
            default:
                throw new IllegalArgumentException("Unknown type: " + type);
        }
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ArrayList<String[]> rows = readTable(ps);
            return rows.size() > 1 ? rows.get(1) : null;
        }
    }

    public ArrayList<String[]> teamsForTournament(int tournamentId) throws SQLException {
        String sql = "SELECT t.team_id, t.team_name FROM Team t JOIN Tournament tr USING (game_id) "
                   + "WHERE tr.tournament_id = ? AND t.team_id NOT IN "
                   + "(SELECT team_id FROM TournamentRegistration WHERE tournament_id = ?) ORDER BY t.team_name";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tournamentId);
            ps.setInt(2, tournamentId);
            ArrayList<String[]> rows = readTable(ps);
            rows.remove(0);
            return rows;
        }
    }

    public ArrayList<String[]> tournamentsForTeam(int teamId) throws SQLException {
        String sql = "SELECT tr.tournament_id, tr.tournament_name FROM Tournament tr JOIN Team t USING (game_id) "
                   + "WHERE t.team_id = ? AND tr.status = 'UPCOMING' AND tr.tournament_id NOT IN "
                   + "(SELECT tournament_id FROM TournamentRegistration WHERE team_id = ?) ORDER BY tr.start_date";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, teamId);
            ps.setInt(2, teamId);
            ArrayList<String[]> rows = readTable(ps);
            rows.remove(0);
            return rows;
        }
    }

    public boolean unregisterTeam(int tournamentId, int teamId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "DELETE FROM TournamentRegistration WHERE tournament_id = ? AND team_id = ?")) {
            ps.setInt(1, tournamentId);
            ps.setInt(2, teamId);
            return ps.executeUpdate() == 1;
        }
    }

    public boolean undoMatchResult(int matchId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("UPDATE TournamentMatch SET home_score = NULL, "
                + "away_score = NULL, status = 'SCHEDULED' WHERE match_id = ? AND status = 'COMPLETED'")) {
            ps.setInt(1, matchId);
            return ps.executeUpdate() == 1;
        }
    }

    public boolean deleteScheduledMatch(int matchId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "DELETE FROM TournamentMatch WHERE match_id = ? AND status = 'SCHEDULED'")) {
            ps.setInt(1, matchId);
            return ps.executeUpdate() == 1;
        }
    }

    public String currentRole(int teamId, int playerId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT team_role FROM TeamMembership "
                + "WHERE team_id = ? AND player_id = ? AND leave_date IS NULL")) {
            ps.setInt(1, teamId);
            ps.setInt(2, playerId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    // =====================================================================
    // JOIN REQUESTS
    // =====================================================================

    public String askToJoin(int playerId, int teamId, String role, String message) throws SQLException {
        if (one("SELECT COUNT(*) FROM TeamMembership WHERE team_id = ? AND player_id = ? AND leave_date IS NULL",
                teamId, playerId).equals("1")) {
            return "NOT DONE: You are already on this team.";
        }
        if (!one("SELECT COUNT(*) FROM JoinRequest WHERE team_id = ? AND player_id = ? AND status = 'PENDING'",
                teamId, playerId).equals("0")) {
            return "NOT DONE: You already asked to join this team. Please wait for the coach to answer.";
        }
        String sql = "INSERT INTO JoinRequest (team_id, player_id, requested_role, message) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, teamId);
            ps.setInt(2, playerId);
            ps.setString(3, role);
            if (message == null || message.trim().isEmpty()) {
                ps.setNull(4, Types.VARCHAR);
            } else {
                ps.setString(4, message.trim());
            }
            ps.executeUpdate();
        }
        return "SUCCESS: Request sent. The coach will see it on their Join requests page.";
    }

    public int pendingRequestId(int playerId, int teamId) throws SQLException {
        return Integer.parseInt(one("SELECT MAX(request_id) FROM JoinRequest WHERE player_id = ? AND team_id = ? "
                + "AND status = 'PENDING'", playerId, teamId));
    }

    public ArrayList<String[]> myRequests(int playerId) throws SQLException {
        String sql = "SELECT j.request_id AS `Request ID`, t.team_id AS `Team ID`, t.team_name AS Team, "
                   + "g.game_name AS Game, CONCAT(c.first_name, ' ', c.last_name) AS Coach, "
                   + "j.requested_role AS `Role asked`, j.requested_at AS Sent, j.status AS Status, "
                   + "j.answered_at AS Answered "
                   + "FROM JoinRequest j JOIN Team t USING (team_id) JOIN Game g USING (game_id) "
                   + "JOIN Coach c USING (coach_id) "
                   + "WHERE j.player_id = ? ORDER BY j.status = 'PENDING' DESC, j.requested_at DESC";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, playerId);
            return readTable(ps);
        }
    }

    public boolean cancelRequest(int requestId, int playerId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("UPDATE JoinRequest SET status = 'CANCELLED', "
                + "answered_at = NOW() WHERE request_id = ? AND player_id = ? AND status = 'PENDING'")) {
            ps.setInt(1, requestId);
            ps.setInt(2, playerId);
            return ps.executeUpdate() == 1;
        }
    }

    public ArrayList<String[]> requestsForCoach(int coachId, boolean waitingOnly) throws SQLException {
        String sql = "SELECT j.request_id AS `Request ID`, p.player_id AS `Player ID`, p.gamer_tag AS `Gamer tag`, "
                   + "t.team_name AS Team, j.requested_role AS `Role asked`, "
                   + "COALESCE(j.message, '-') AS Message, j.requested_at AS Sent, j.status AS Status, "
                   + "CONCAT(p.first_name, ' ', p.last_name) AS Name, p.country AS Country, "
                   + "(SELECT GROUP_CONCAT(t2.team_name SEPARATOR ', ') FROM TeamMembership m "
                   + "   JOIN Team t2 USING (team_id) "
                   + "  WHERE m.player_id = p.player_id AND m.leave_date IS NULL) AS `Current teams` "
                   + "FROM JoinRequest j JOIN Team t USING (team_id) JOIN Player p USING (player_id) "
                   + "WHERE t.coach_id = ? " + (waitingOnly ? "AND j.status = 'PENDING' " : "")
                   + "ORDER BY j.status = 'PENDING' DESC, j.requested_at";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, coachId);
            return readTable(ps);
        }
    }

    public String[] requestInfo(int requestId) throws SQLException {
        String sql = "SELECT j.team_id, t.team_name, j.player_id, p.gamer_tag, j.requested_role, j.status "
                   + "FROM JoinRequest j JOIN Team t USING (team_id) JOIN Player p USING (player_id) "
                   + "WHERE j.request_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, requestId);
            ArrayList<String[]> rows = readTable(ps);
            return rows.size() > 1 ? rows.get(1) : null;
        }
    }

    public String approveRequest(int requestId, int coachId, String role) throws SQLException {
        try (CallableStatement cs = conn.prepareCall("{CALL sp_ApproveJoinRequest(?, ?, ?, ?, ?)}")) {
            cs.setInt(1, requestId);
            cs.setInt(2, coachId);
            cs.setString(3, role);
            cs.registerOutParameter(4, Types.TINYINT);
            cs.registerOutParameter(5, Types.VARCHAR);
            cs.execute();
            return procedureResult(cs, 4);
        }
    }

    public boolean declineRequest(int requestId, int coachId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("UPDATE JoinRequest j JOIN Team t USING (team_id) "
                + "SET j.status = 'DECLINED', j.answered_at = NOW() "
                + "WHERE j.request_id = ? AND t.coach_id = ? AND j.status = 'PENDING'")) {
            ps.setInt(1, requestId);
            ps.setInt(2, coachId);
            return ps.executeUpdate() == 1;
        }
    }

    public boolean reopenRequest(int requestId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE JoinRequest SET status = 'PENDING', answered_at = NULL WHERE request_id = ?")) {
            ps.setInt(1, requestId);
            return ps.executeUpdate() == 1;
        }
    }

    public String[] teamCoach(int teamId) throws SQLException {
        String sql = "SELECT CONCAT(c.first_name, ' ', c.last_name), c.years_experience, COALESCE(c.phone, '-'), "
                   + "u.email, COALESCE((SELECT GROUP_CONCAT(o.team_name ORDER BY o.team_name SEPARATOR ', ') "
                   + "   FROM Team o WHERE o.coach_id = c.coach_id AND o.team_id <> t.team_id), '-') "
                   + "FROM Team t JOIN Coach c USING (coach_id) JOIN UserAccount u USING (user_id) "
                   + "WHERE t.team_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, teamId);
            ArrayList<String[]> rows = readTable(ps);
            return rows.size() > 1 ? rows.get(1) : null;
        }
    }

    // =====================================================================
    // DROP OUT OF A TOURNAMENT
    // =====================================================================

    public String withdrawTeam(int tournamentId, int teamId) throws SQLException {
        try (CallableStatement cs = conn.prepareCall("{CALL sp_WithdrawTeamFromTournament(?, ?, ?, ?)}")) {
            cs.setInt(1, tournamentId);
            cs.setInt(2, teamId);
            cs.registerOutParameter(3, Types.TINYINT);
            cs.registerOutParameter(4, Types.VARCHAR);
            cs.execute();
            return procedureResult(cs, 3);
        }
    }

    public ArrayList<String[]> openTournamentsOfTeam(int teamId) throws SQLException {
        String sql = "SELECT tr.tournament_id, tr.tournament_name FROM TournamentRegistration r "
                   + "JOIN Tournament tr USING (tournament_id) "
                   + "WHERE r.team_id = ? AND tr.status <> 'COMPLETED' ORDER BY tr.start_date";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, teamId);
            ArrayList<String[]> rows = readTable(ps);
            rows.remove(0);
            return rows;
        }
    }

    public ArrayList<String[]> teamsInTournament(int tournamentId) throws SQLException {
        String sql = "SELECT t.team_id, t.team_name FROM TournamentRegistration r JOIN Team t USING (team_id) "
                   + "WHERE r.tournament_id = ? ORDER BY t.team_name";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tournamentId);
            ArrayList<String[]> rows = readTable(ps);
            rows.remove(0);
            return rows;
        }
    }

    public int plannedMatches(int tournamentId, int teamId) throws SQLException {
        return Integer.parseInt(one("SELECT COUNT(*) FROM TournamentMatch WHERE tournament_id = ? "
                + "AND status = 'SCHEDULED' AND (home_team_id = ? OR away_team_id = ?)", tournamentId, teamId, teamId));
    }

    // =====================================================================
    // CREATE A TEAM
    // =====================================================================

    public boolean teamNameExists(String name) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM Team WHERE team_name = ?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public int addTeam(String name, int gameId, int coachId, String region, String founded) throws SQLException {
        String sql = "INSERT INTO Team (team_name, game_id, coach_id, region, founded_date) VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name);
            ps.setInt(2, gameId);
            ps.setInt(3, coachId);
            ps.setString(4, region);
            ps.setDate(5, java.sql.Date.valueOf(founded));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                keys.next();
                return keys.getInt(1);
            }
        }
    }

    public boolean deleteNewTeam(int teamId) throws SQLException {
        String sql = "DELETE FROM Team WHERE team_id = ? "
                   + "AND NOT EXISTS (SELECT 1 FROM TeamMembership WHERE team_id = ?) "
                   + "AND NOT EXISTS (SELECT 1 FROM TournamentRegistration WHERE team_id = ?) "
                   + "AND NOT EXISTS (SELECT 1 FROM TournamentMatch WHERE home_team_id = ? OR away_team_id = ?) "
                   + "AND NOT EXISTS (SELECT 1 FROM JoinRequest WHERE team_id = ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 1; i <= 6; i++) {
                ps.setInt(i, teamId);
            }
            return ps.executeUpdate() == 1;
        }
    }

    public boolean schemaIsCurrent() {
        try {
            return one("SELECT (SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() "
                     + "AND table_name = 'JoinRequest') + (SELECT COUNT(*) FROM information_schema.routines "
                     + "WHERE routine_schema = DATABASE() AND routine_name IN ('sp_ApproveJoinRequest', "
                     + "'sp_WithdrawTeamFromTournament'))").equals("3");
        } catch (SQLException e) {
            return false;
        }
    }

    public int[] tournamentDeleteSize(int tournamentId) throws SQLException {
        return new int[] {
            Integer.parseInt(one("SELECT COUNT(*) FROM TournamentRegistration WHERE tournament_id = ?", tournamentId)),
            Integer.parseInt(one("SELECT COUNT(*) FROM TournamentMatch WHERE tournament_id = ?", tournamentId)),
            Integer.parseInt(one("SELECT COUNT(*) FROM PlayerMatchStat s JOIN TournamentMatch m "
                    + "USING (match_id) WHERE m.tournament_id = ?", tournamentId)),
        };
    }
}

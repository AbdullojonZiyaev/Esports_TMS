-- ISTE 330 Esports Tournament Management System
-- Schema only (tables + keys)

DROP DATABASE IF EXISTS esports_tms_erd;
CREATE DATABASE esports_tms_erd;
USE esports_tms_erd;

CREATE TABLE UserAccount (
    user_id INT NOT NULL AUTO_INCREMENT, username VARCHAR(30) NOT NULL,
    password_hash CHAR(64) NOT NULL, password_salt CHAR(32) NOT NULL,
    role ENUM('DIRECTOR','COACH','PLAYER') NOT NULL, email VARCHAR(100) NOT NULL,
    is_active TINYINT(1) NOT NULL DEFAULT 1, created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT pk_useraccount PRIMARY KEY (user_id),
    CONSTRAINT uq_useraccount_username UNIQUE (username),
    CONSTRAINT uq_useraccount_email UNIQUE (email));

CREATE TABLE Director (
    director_id INT NOT NULL AUTO_INCREMENT, user_id INT NOT NULL,
    first_name VARCHAR(50) NOT NULL, last_name VARCHAR(50) NOT NULL, phone VARCHAR(20) NULL,
    CONSTRAINT pk_director PRIMARY KEY (director_id),
    CONSTRAINT uq_director_user UNIQUE (user_id),
    CONSTRAINT fk_director_user FOREIGN KEY (user_id) REFERENCES UserAccount(user_id));

CREATE TABLE Coach (
    coach_id INT NOT NULL AUTO_INCREMENT, user_id INT NOT NULL,
    first_name VARCHAR(50) NOT NULL, last_name VARCHAR(50) NOT NULL, phone VARCHAR(20) NULL,
    years_experience TINYINT NOT NULL DEFAULT 0,
    CONSTRAINT pk_coach PRIMARY KEY (coach_id),
    CONSTRAINT uq_coach_user UNIQUE (user_id),
    CONSTRAINT fk_coach_user FOREIGN KEY (user_id) REFERENCES UserAccount(user_id));

CREATE TABLE Player (
    player_id INT NOT NULL AUTO_INCREMENT, user_id INT NOT NULL,
    first_name VARCHAR(50) NOT NULL, last_name VARCHAR(50) NOT NULL,
    gamer_tag VARCHAR(30) NOT NULL, date_of_birth DATE NOT NULL, country VARCHAR(50) NOT NULL,
    CONSTRAINT pk_player PRIMARY KEY (player_id),
    CONSTRAINT uq_player_user UNIQUE (user_id),
    CONSTRAINT uq_player_gamertag UNIQUE (gamer_tag),
    CONSTRAINT fk_player_user FOREIGN KEY (user_id) REFERENCES UserAccount(user_id));

CREATE TABLE Game (
    game_id INT NOT NULL AUTO_INCREMENT, game_name VARCHAR(50) NOT NULL,
    genre VARCHAR(30) NOT NULL, publisher VARCHAR(50) NOT NULL, players_per_team TINYINT NOT NULL,
    CONSTRAINT pk_game PRIMARY KEY (game_id),
    CONSTRAINT uq_game_name UNIQUE (game_name));

CREATE TABLE Team (
    team_id INT NOT NULL AUTO_INCREMENT, team_name VARCHAR(50) NOT NULL,
    game_id INT NOT NULL, coach_id INT NOT NULL, region VARCHAR(30) NOT NULL, founded_date DATE NOT NULL,
    CONSTRAINT pk_team PRIMARY KEY (team_id),
    CONSTRAINT uq_team_name UNIQUE (team_name),
    CONSTRAINT fk_team_game  FOREIGN KEY (game_id)  REFERENCES Game(game_id),
    CONSTRAINT fk_team_coach FOREIGN KEY (coach_id) REFERENCES Coach(coach_id));

-- M:N  Player <-> Team
CREATE TABLE TeamMembership (
    team_id INT NOT NULL, player_id INT NOT NULL, join_date DATE NOT NULL, leave_date DATE NULL,
    team_role ENUM('CAPTAIN','STARTER','SUBSTITUTE') NOT NULL DEFAULT 'STARTER',
    CONSTRAINT pk_teammembership PRIMARY KEY (team_id, player_id),
    CONSTRAINT fk_tm_team   FOREIGN KEY (team_id)   REFERENCES Team(team_id),
    CONSTRAINT fk_tm_player FOREIGN KEY (player_id) REFERENCES Player(player_id));

CREATE TABLE Tournament (
    tournament_id INT NOT NULL AUTO_INCREMENT, tournament_name VARCHAR(80) NOT NULL,
    game_id INT NOT NULL, director_id INT NOT NULL, start_date DATE NOT NULL, end_date DATE NOT NULL,
    location VARCHAR(80) NOT NULL, prize_pool DECIMAL(10,2) NOT NULL DEFAULT 0.00, max_teams TINYINT NOT NULL,
    status ENUM('UPCOMING','ONGOING','COMPLETED') NOT NULL DEFAULT 'UPCOMING',
    CONSTRAINT pk_tournament PRIMARY KEY (tournament_id),
    CONSTRAINT uq_tournament_name UNIQUE (tournament_name),
    CONSTRAINT fk_tournament_game     FOREIGN KEY (game_id)     REFERENCES Game(game_id),
    CONSTRAINT fk_tournament_director FOREIGN KEY (director_id) REFERENCES Director(director_id));

-- M:N Team <-> Tournament
CREATE TABLE TournamentRegistration (
    tournament_id INT NOT NULL, team_id INT NOT NULL, registration_date DATE NOT NULL, seed_number TINYINT NULL,
    CONSTRAINT pk_tournamentregistration PRIMARY KEY (tournament_id, team_id),
    CONSTRAINT fk_tr_tournament FOREIGN KEY (tournament_id) REFERENCES Tournament(tournament_id) ON DELETE CASCADE,
    CONSTRAINT fk_tr_team       FOREIGN KEY (team_id)       REFERENCES Team(team_id));

CREATE TABLE TournamentMatch (
    match_id INT NOT NULL AUTO_INCREMENT, tournament_id INT NOT NULL,
    home_team_id INT NOT NULL, away_team_id INT NOT NULL, round_name VARCHAR(30) NOT NULL,
    scheduled_at DATETIME NOT NULL, venue VARCHAR(80) NOT NULL,
    home_score TINYINT NULL, away_score TINYINT NULL,
    status ENUM('SCHEDULED','COMPLETED','CANCELLED') NOT NULL DEFAULT 'SCHEDULED',
    CONSTRAINT pk_tournamentmatch PRIMARY KEY (match_id),
    CONSTRAINT fk_match_tournament FOREIGN KEY (tournament_id) REFERENCES Tournament(tournament_id) ON DELETE CASCADE,
    CONSTRAINT fk_match_home FOREIGN KEY (home_team_id) REFERENCES Team(team_id),
    CONSTRAINT fk_match_away FOREIGN KEY (away_team_id) REFERENCES Team(team_id));

-- M:N Player <-> TournamentMatch
CREATE TABLE PlayerMatchStat (
    match_id INT NOT NULL, player_id INT NOT NULL,
    kills SMALLINT NOT NULL DEFAULT 0, deaths SMALLINT NOT NULL DEFAULT 0, assists SMALLINT NOT NULL DEFAULT 0,
    CONSTRAINT pk_playermatchstat PRIMARY KEY (match_id, player_id),
    CONSTRAINT fk_pms_match  FOREIGN KEY (match_id)  REFERENCES TournamentMatch(match_id) ON DELETE CASCADE,
    CONSTRAINT fk_pms_player FOREIGN KEY (player_id) REFERENCES Player(player_id));

-- player asks to join a team and the coach answers (Player <-> Team requests)
CREATE TABLE JoinRequest (
    request_id INT NOT NULL AUTO_INCREMENT, team_id INT NOT NULL, player_id INT NOT NULL,
    requested_role ENUM('CAPTAIN','STARTER','SUBSTITUTE') NOT NULL DEFAULT 'STARTER',
    message VARCHAR(200) NULL,
    status ENUM('PENDING','APPROVED','DECLINED','CANCELLED') NOT NULL DEFAULT 'PENDING',
    requested_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP, answered_at DATETIME NULL,
    CONSTRAINT pk_joinrequest PRIMARY KEY (request_id),
    CONSTRAINT fk_jr_team   FOREIGN KEY (team_id)   REFERENCES Team(team_id),
    CONSTRAINT fk_jr_player FOREIGN KEY (player_id) REFERENCES Player(player_id));
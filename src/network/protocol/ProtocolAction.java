package network.protocol;

/** Canonical action names. Later Phase 3 batches extend this list. */
public final class ProtocolAction {
    public static final String HELLO = "HELLO";
    public static final String PING = "PING";
    public static final String REGISTER = "REGISTER";
    public static final String CHECK_USERNAME = "CHECK_USERNAME";
    public static final String LOGIN = "LOGIN";
    public static final String GET_PROFILE = "GET_PROFILE";
    public static final String UPDATE_PROFILE = "UPDATE_PROFILE";
    public static final String LOGOUT = "LOGOUT";
    public static final String GET_LEADERBOARD = "GET_LEADERBOARD";
    public static final String INVITE_PLAYER = "INVITE_PLAYER";
    public static final String RESPOND_TO_INVITE = "RESPOND_TO_INVITE";
    public static final String CANCEL_INVITE = "CANCEL_INVITE";
    public static final String JOIN_RANDOM_QUEUE = "JOIN_RANDOM_QUEUE";
    public static final String LEAVE_RANDOM_QUEUE = "LEAVE_RANDOM_QUEUE";
    public static final String MATCH_INVITE_RECEIVED = "MATCH_INVITE_RECEIVED";
    public static final String MATCH_INVITE_DECLINED = "MATCH_INVITE_DECLINED";
    public static final String MATCH_FOUND = "MATCH_FOUND";
    public static final String MATCHMAKING_CANCELLED = "MATCHMAKING_CANCELLED";
    public static final String JOIN_MATCH = "JOIN_MATCH";
    public static final String GET_MATCH_STATE = "GET_MATCH_STATE";
    public static final String SUBMIT_MATCH_ACTION = "SUBMIT_MATCH_ACTION";
    public static final String LEAVE_MATCH = "LEAVE_MATCH";
    public static final String MATCH_STATE = "MATCH_STATE";
    public static final String MATCH_ENDED = "MATCH_ENDED";
    public static final String SEND_REACTION = "SEND_REACTION";
    public static final String MATCH_REACTION = "MATCH_REACTION";
    public static final String PROTOCOL_ERROR = "PROTOCOL_ERROR";
    public static final String SERVER_SHUTDOWN = "SERVER_SHUTDOWN";
    public static final String SUBMIT_SCORED_GAME_RESULT = "SUBMIT_SCORED_GAME_RESULT";

    private ProtocolAction() {
    }
}

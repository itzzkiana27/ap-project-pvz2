package server.account;

import java.util.ArrayList;
import java.util.List;

/** Gson persistence root with room for future schema migration metadata. */
final class ServerAccountFile {
    private int schemaVersion = 1;
    private List<ServerAccountRecord> accounts = new ArrayList<>();

    int getSchemaVersion() {
        return schemaVersion;
    }

    List<ServerAccountRecord> getAccounts() {
        if (accounts == null) {
            accounts = new ArrayList<>();
        }
        return accounts;
    }

    void setAccounts(List<ServerAccountRecord> accounts) {
        this.accounts = accounts == null ? new ArrayList<>() : accounts;
    }
}

CREATE TABLE garage_search(
 id TEXT PRIMARY KEY, task INTEGER NOT NULL REFERENCES task, area TEXT NOT NULL,
 status TEXT NOT NULL, remote_id TEXT, started INTEGER NOT NULL DEFAULT(unixepoch()),
 checked INTEGER NOT NULL DEFAULT 0, chosen INTEGER
);
CREATE INDEX garage_search_task ON garage_search(task);
CREATE UNIQUE INDEX garage_search_active ON garage_search(task) WHERE status IN ('waiting','review');
CREATE TABLE garage_option(
 search TEXT NOT NULL REFERENCES garage_search ON DELETE CASCADE, slot INTEGER NOT NULL,
 name TEXT NOT NULL, location TEXT NOT NULL, service TEXT NOT NULL, source TEXT NOT NULL,
 PRIMARY KEY(search,slot)
);

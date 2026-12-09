INSERT INTO task(id,original,goal) VALUES
(1,'Visit family over Christmas','Visit family over Christmas'),
(2,'Return the loft conversion paperwork to building control','Return the completed paperwork to building control');
INSERT INTO item(task,text) VALUES (1,'Who needs a theatre ticket from our side?'),(1,'Arrange presents before the visit'),(2,'Find the original building control request');
INSERT INTO evidence(task,text,private) VALUES (1,'My sister-in-law has already looked into theatre times.',0),(2,'I need to contact the builders and gather information and signatures.',0);
INSERT INTO history(task,at,event) VALUES (1,'2026-12-09','Captured the Christmas visit and existing theatre research'),(2,'2026-12-09','Captured the building control return');
INSERT INTO proposal(task,revision,status) SELECT id,revision,'queued' FROM task;

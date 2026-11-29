const express = require("express");
const todosRouter = require("./routes/todos");
const { requestLogger } = require("./middleware/logger");

/** Builds the Express application with its middleware and routers. */
function createApp() {
  const app = express();
  app.use(express.json());
  app.use(requestLogger);
  app.use("/api/todos", todosRouter);
  app.get("/health", health);
  return app;
}

function health(req, res) {
  res.json({ status: "ok" });
}

module.exports = { createApp };

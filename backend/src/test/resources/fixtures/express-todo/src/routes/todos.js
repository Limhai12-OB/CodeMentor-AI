const express = require("express");
const controller = require("../controllers/todoController");
const { listTodos, createTodo, removeTodo } = require("../controllers/todoController");

const router = express.Router();

router.get("/", listTodos);
router.post("/", createTodo);
router.delete("/:id", removeTodo);
router.patch("/:id/done", controller.completeTodo);

module.exports = router;

const { store } = require("../store/todoStore");

/** Lists all todos, optionally only open ones. */
function listTodos(req, res) {
  const onlyOpen = req.query.open === "true";
  res.json(onlyOpen ? store.open() : store.all());
}

async function createTodo(req, res) {
  if (!req.body || !req.body.title) {
    return res.status(400).json({ error: "title is required" });
  }
  const { slugify } = await import("../utils/slug.mjs");
  const todo = store.add({ title: req.body.title, slug: slugify(req.body.title) });
  res.status(201).json(todo);
}

function removeTodo(req, res) {
  const removed = store.remove(Number(req.params.id));
  res.status(removed ? 204 : 404).end();
}

function completeTodo(req, res) {
  const todo = store.complete(Number(req.params.id));
  return todo ? res.json(todo) : res.status(404).end();
}

module.exports = { listTodos, createTodo, removeTodo, completeTodo };

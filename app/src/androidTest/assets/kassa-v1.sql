CREATE TABLE genres (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL UNIQUE CHECK(length(trim(name)) > 0)
);

CREATE TABLE plays (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    title TEXT NOT NULL CHECK(length(trim(title)) > 0),
    description TEXT NOT NULL,
    genre_id INTEGER NOT NULL REFERENCES genres(id)
);

CREATE TABLE shows (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    play_id INTEGER NOT NULL REFERENCES plays(id),
    starts_at INTEGER NOT NULL,
    price INTEGER NOT NULL CHECK(price > 0)
);

CREATE TABLE users (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    login TEXT NOT NULL UNIQUE CHECK(length(trim(login)) > 0),
    name TEXT NOT NULL CHECK(length(trim(name)) > 0),
    role TEXT NOT NULL CHECK(role IN ('VIEWER', 'ADMIN'))
);

CREATE TABLE orders (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id INTEGER NOT NULL REFERENCES users(id),
    show_id INTEGER NOT NULL REFERENCES shows(id),
    created_at INTEGER NOT NULL,
    UNIQUE(id, show_id)
);

CREATE TABLE tickets (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    order_id INTEGER NOT NULL,
    show_id INTEGER NOT NULL,
    seat INTEGER NOT NULL CHECK(seat BETWEEN 1 AND 20),
    price INTEGER NOT NULL CHECK(price > 0),
    UNIQUE(show_id, seat),
    FOREIGN KEY (order_id, show_id) REFERENCES orders(id, show_id) ON DELETE CASCADE
);

INSERT INTO users VALUES (7, 'demo', 'Демозритель', 'VIEWER');
INSERT INTO genres VALUES (1, 'Драма'), (2, 'Комедия'), (3, 'Балет'), (4, 'Опера');
INSERT INTO plays VALUES
    (1, 'Чайка', 'Пьеса Антона Чехова о театре, призвании и непростых отношениях в загородной усадьбе.', 1),
    (2, 'Ревизор', 'Комедия Николая Гоголя о городничем и чиновниках, принявших случайного гостя за проверяющего.', 2),
    (3, 'Щелкунчик', 'Зимняя сказка на музыку Петра Чайковского о рождественском сне и волшебном королевстве.', 3),
    (4, 'Евгений Онегин', 'Лирические сцены по роману Александра Пушкина в сопровождении живого оркестра.', 4);

INSERT INTO shows VALUES
    (11, 1, 1800000000, 1200),
    (12, 2, 1800086400, 1000),
    (13, 3, 1800172800, 1800),
    (14, 1, 1800259200, 1400),
    (15, 4, 1800345600, 1600);

INSERT INTO orders VALUES (19, 7, 11, 1799996400);
INSERT INTO tickets VALUES (1, 19, 11, 6, 1100), (2, 19, 11, 7, 1100);
PRAGMA user_version = 1;

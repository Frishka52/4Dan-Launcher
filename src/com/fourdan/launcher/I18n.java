package com.fourdan.launcher;

import java.util.HashMap;
import java.util.Map;

final class I18n {
    private static String language = "en";
    private static final Map<String, String[]> STRINGS = new HashMap<>();

    private static void add(String key, String en, String ru) { STRINGS.put(key, new String[]{en, ru}); }

    static {
        add("home", "Home", "Главная");
        add("builds", "Builds", "Сборки");
        add("settings", "Settings", "Настройки");
        add("launcher_version", "4Dan Launcher · v%s", "4Dan Launcher · v%s");
        add("profile", "Profile", "Профиль");
        add("console", "Console", "Консоль");
        add("minimize", "Minimize", "Свернуть");
        add("close", "Close", "Закрыть");

        add("play", "PLAY", "ИГРАТЬ");
        add("stop", "STOP", "СТОП");
        add("preparing", "PREPARING…", "ПОДГОТОВКА…");
        add("download", "DOWNLOAD", "ЗАГРУЗИТЬ");
        add("configure", "CONFIGURE", "НАСТРОИТЬ");
        add("setup_look", "Make it yours", "Настройте внешний вид");
        add("setup_look_sub", "Pick the colours. You can change them later in Settings.", "Выберите цвета. Их можно изменить позже в настройках.");
        add("setup_memory", "Memory for Minecraft", "Память для Minecraft");
        add("setup_memory_sub", "How much RAM the game may use. About 4 GB suits most players.", "Сколько ОЗУ может занимать игра. Большинству хватает около 4 ГБ.");
        add("setup_profile", "Your profile", "Ваш профиль");
        add("setup_profile_sub", "A local profile on this computer. Its name is your name in the game.", "Локальный профиль на этом компьютере. Его имя будет вашим ником в игре.");
        add("setup_later", "LATER, OR SIGN IN", "ПОЗЖЕ ИЛИ ВОЙТИ");
        add("setup_done", "All set!", "Всё готово!");
        add("setup_done_sub", "The launcher is ready. Enjoy the game.", "Лаунчер настроен. Приятной игры.");
        add("setup_start", "START", "НАЧАТЬ");
        add("version_search", "Find a version", "Поиск версии");
        add("dl_yes", "downloaded", "скачана");
        add("dl_no", "not downloaded", "не скачана");
        add("build_mode", "Build mode", "Режим сборок");
        add("mode_builds", "Builds", "Сборки");
        add("mode_versions", "Versions, loader at launch", "Версии, загрузчик при запуске");
        add("mode_direct", "No builds", "Без сборок");
        add("pick_title", "What to launch", "Что запустить");
        add("setup_next", "NEXT", "ДАЛЕЕ");
        add("setup_err_name", "The name needs 3–16 characters: A–Z, 0–9 or underscore.", "Имя: 3–16 символов, латиница, цифры или знак подчёркивания.");
        add("setup_err_password", "The password needs at least 6 characters.", "Пароль должен быть не короче 6 символов.");
        add("setup_err_match", "The passwords do not match.", "Пароли не совпадают.");
        add("setup_err_taken", "This name is already registered on this computer.", "Это имя уже занято на этом компьютере.");
        add("back", "BACK", "НАЗАД");
        add("mod_list", "MOD LIST", "СПИСОК МОДОВ");
        add("add_build", "ADD BUILD", "ДОБАВИТЬ СБОРКУ");
        add("open_folder", "OPEN GAME FOLDER", "ОТКРЫТЬ ПАПКУ ИГРЫ");
        add("website", "WEBSITE", "НАШ САЙТ");
        add("empty_desc", "Add a Minecraft build to start playing.", "Добавьте сборку Minecraft, чтобы начать играть.");
        add("desc_vanilla", "Vanilla survival on Minecraft %s, the way its developers made it. Worlds and resource packs are kept separate from your other builds.",
                "Ванильное выживание на Minecraft %s. Игра такая, какой её задумали разработчики. Миры и ресурспаки хранятся отдельно от других сборок.");
        add("desc_modded", "Minecraft %s with %s loader %s. Mods, worlds and resource packs are kept separate from your other builds.", "Minecraft %s с загрузчиком %s %s. Моды, миры и ресурспаки хранятся отдельно от других сборок.");

        add("played", "Time played", "Сыграно");
        add("hours", "%s h", "%s ч");
        add("level", "Level %d", "%d уровень");
        add("sign_in", "Sign in", "Войти");
        add("downloading", "Preparing %s", "Загрузка %s");
        add("running", "Minecraft is running", "Minecraft запущен");

        add("builds_sub", "Separate game profiles: Vanilla, Fabric, Forge and OptiFine.", "Отдельные игровые профили: Vanilla, Fabric, Forge и OptiFine.");
        add("selected", "Selected", "Выбрана");
        add("more", "More actions", "Ещё");
        add("game_settings", "Memory and Java settings", "Настройки памяти и Java");
        add("remove_build", "Remove build", "Удалить сборку");
        add("remove_msg", "Remove build “%s”? Game files in its folder will stay on disk.",
                "Удалить сборку «%s»? Файлы игры в её папке останутся на диске.");
        add("remove", "REMOVE", "УДАЛИТЬ");
        add("cancel", "CANCEL", "ОТМЕНА");
        add("ok", "OK", "OK");

        add("mods", "MODS", "МОДЫ");
        add("mods_none_modded", "No mods yet. Download a mod for Minecraft %s with %s and put the .jar file in the mods folder.", "Модов пока нет. Скачайте мод для Minecraft %s под %s и положите .jar-файл в папку модов.");
        add("mods_none_vanilla", "This build does not load mods. Create a Fabric or Forge build to use them.", "Эта сборка не загружает моды. Для модов создайте сборку Fabric или Forge.");
        add("mods_vanilla_files", "This is a Vanilla build: the files below are not loaded.",
                "Это сборка Vanilla: файлы ниже не загружаются.");
        add("mods_count", "Files in the mods folder: %d", "Файлов в папке модов: %d");
        add("open_mods", "OPEN MODS FOLDER", "ОТКРЫТЬ ПАПКУ МОДОВ");

        add("new_build", "New build", "Новая сборка");
        add("name", "Build name", "Название сборки");
        add("version", "Minecraft version", "Версия Minecraft");
        add("loader", "Mod loader", "Загрузчик модов");
        add("loader_auto", "The loader version is selected automatically.", "Версия загрузчика выбирается автоматически.");
        add("create_build", "CREATE BUILD", "СОЗДАТЬ");

        add("appearance", "Appearance", "Внешний вид");
        add("game_java", "Game and Java", "Игра и Java");
        add("integrations", "Integrations", "Интеграции");
        add("language", "Language", "Язык");
        add("theme", "Theme", "Тема");
        add("dark", "Dark", "Тёмная");
        add("light", "Light", "Светлая");
        add("accent", "Accent colour", "Цвет акцента");
        add("accent_0", "Violet", "Фиолетовый");
        add("accent_1", "Blue", "Синий");
        add("accent_2", "Teal", "Бирюзовый");
        add("accent_3", "Green", "Зелёный");
        add("accent_4", "Rose", "Розовый");
        add("accent_5", "Orange", "Оранжевый");
        add("wallpaper", "Wallpaper", "Обои");
        add("images", "Images", "Изображения");
        add("browse", "BROWSE", "ОБЗОР");
        add("ram", "Allocated RAM", "Выделенная память");
        add("ram_hint", "Enter an exact whole number of gigabytes.", "Укажите точное целое число гигабайт.");
        add("gb", "GB", "ГБ");
        add("java", "Java executable", "Файл Java");
        add("choose_java", "Choose Java executable", "Выберите исполняемый файл Java");
        add("extra_args", "Extra JVM arguments", "Аргументы JVM");
        add("snow", "Falling snow", "Падающий снег");
        add("loader_unknown", "%s — list not loaded", "%s — список не загружен");
        add("loader_checking", "%s — checking…", "%s — проверяем…");
        add("desc_optifine", "Minecraft %s with OptiFine %s. Worlds and resource packs are kept separate from your other builds.",
                "Minecraft %s с OptiFine %s. Миры и ресурспаки хранятся отдельно от других сборок.");
        add("loader_off", "%s — not available", "%s — недоступен");
        add("loaders_missing", "Not available for Minecraft %s: %s.", "Для Minecraft %s недоступны: %s.");
        add("close_after", "Minimize when the game starts", "Сворачивать при запуске игры");
        add("discord", "Discord Rich Presence", "Discord Rich Presence");
        add("discord_id_configured", "Application ID is configured.", "Application ID настроен.");
        add("discord_id_missing", "Application ID is missing: check resources/discord.json and rebuild.",
                "Application ID не указан: проверьте resources/discord.json и пересоберите лаунчер.");
        add("save", "SAVE SETTINGS", "СОХРАНИТЬ НАСТРОЙКИ");
        add("saved", "Settings saved.", "Настройки сохранены.");
        add("ram_invalid_title", "Invalid RAM value", "Неверное значение памяти");
        add("ram_invalid", "Enter a whole number between 1 and %d GB.", "Введите целое число от 1 до %d ГБ.");

        add("logout", "LOG OUT", "ВЫЙТИ");
        add("signed_out", "You have logged out.", "Вы вышли из профиля.");
        add("reset", "RESET", "СБРОСИТЬ");
        add("reset_title", "Reset settings", "Сброс настроек");
        add("reset_msg", "Reset theme, language, colour, wallpaper, memory, Java and integration settings to their defaults? Profiles and builds are kept.",
                "Вернуть тему, язык, цвет, обои, память, Java и интеграции к значениям по умолчанию? Профили и сборки сохранятся.");
        add("reset_yes", "RESET", "СБРОСИТЬ");
        add("local_profile", "Local profile", "Локальный профиль");
        add("switch_profile", "SWITCH PROFILE", "СМЕНИТЬ ПРОФИЛЬ");
        add("ely_title", "Ely.by — skins and sign-in", "Ely.by — скины и вход");
        add("ely_unlinked", "Not connected", "Не подключён");
        add("ely_linked", "Connected as %s", "Подключён: %s");
        add("ely_desc", "Link an Ely.by profile to use its player UUID and skin service on supported servers.",
                "Привяжите профиль Ely.by, чтобы использовать его UUID и скины на поддерживающих серверах.");
        add("ely_connect", "CONNECT ELY.BY", "ПОДКЛЮЧИТЬ ELY.BY");
        add("ely_disconnect", "DISCONNECT", "ОТКЛЮЧИТЬ");
        add("ely_disconnected", "Ely.by disconnected.", "Ely.by отключён.");
        add("security_title", "Account security", "Безопасность аккаунта");
        add("security_text", "Local passwords are stored as salted PBKDF2 hashes. Your Ely.by password is used only for the HTTPS sign-in request and is never saved. The Ely.by access token is kept in the operating system credential store when available and refreshed on startup.",
                "Локальные пароли хранятся в виде PBKDF2-хешей с солью. Пароль Ely.by используется только для запроса входа по HTTPS и не сохраняется. Токен Ely.by по возможности хранится в системном хранилище учётных данных и обновляется при запуске.");

        add("username", "Username", "Имя пользователя");
        add("password", "Password", "Пароль");
        add("repeat", "Repeat password", "Повторите пароль");
        add("login", "LOG IN", "ВОЙТИ");
        add("register", "CREATE PROFILE", "СОЗДАТЬ ПРОФИЛЬ");
        add("account_title", "4Dan profile", "Профиль 4Dan");
        add("create_sub", "Create your local launcher profile.", "Создайте локальный профиль лаунчера.");
        add("login_sub", "Sign in to your local launcher profile.", "Войдите в локальный профиль лаунчера.");
        add("have_profile", "Already have a profile? Log in", "Уже есть профиль? Войти");
        add("need_profile", "Need a profile? Create one", "Нет профиля? Создать");
        add("signed_in", "Signed in as %s.", "Вы вошли как %s.");

        add("ely_auth", "Ely.by sign-in", "Вход через Ely.by");
        add("ely_note", "Your password is sent only to authserver.ely.by over HTTPS and is not saved by 4Dan.",
                "Пароль отправляется только на authserver.ely.by по HTTPS и не сохраняется.");
        add("ely_user", "Ely.by username or email", "Имя пользователя или e-mail Ely.by");
        add("connect", "CONNECT", "ПОДКЛЮЧИТЬ");
        add("connecting", "Connecting to Ely.by…", "Подключение к Ely.by…");
        add("tfa_title", "Two-factor authentication", "Двухфакторная аутентификация");
        add("tfa_msg", "Enter your current 6-digit Ely.by code.", "Введите текущий 6-значный код Ely.by.");
        add("ely_saved", "Ely.by connected. Session saved securely.", "Ely.by подключён. Сессия надёжно сохранена.");
        add("ely_nostore", "Ely.by connected, but this OS has no supported credential store.",
                "Ely.by подключён, но в этой ОС нет поддерживаемого хранилища учётных данных.");

        add("checking_latest", "Checking the latest Minecraft release…", "Проверяем последнюю версию Minecraft…");
        add("added_latest", "Added a build with the latest release %s.", "Добавлена сборка с последней версией %s.");
        add("version_fail", "Could not load the Minecraft version list. Check your internet connection.",
                "Не удалось загрузить список версий Minecraft. Проверьте интернет.");
        add("loading_versions", "Loading Minecraft versions…", "Загружаем список версий…");
        add("versions_fail_title", "Could not load Minecraft versions", "Не удалось загрузить версии");
        add("creating", "Creating build…", "Создаём сборку…");
        add("created", "Build created: %s", "Сборка создана: %s");
        add("create_fail_title", "Could not create build", "Не удалось создать сборку");
        add("refreshing_ely", "Refreshing the saved Ely.by session. Try again in a moment.",
                "Обновляем сессию Ely.by. Повторите через несколько секунд.");
        add("preparing_x", "Preparing %s…", "Подготовка %s…");
        add("closed_exit", "Minecraft closed · exit code %d", "Minecraft закрыт · код выхода %d");
        add("launch_failed", "Launch failed.", "Запуск не удался.");
        add("launch_failed_title", "Minecraft could not be started", "Не удалось запустить Minecraft");
        add("stopping", "Stopping Minecraft…", "Останавливаем Minecraft…");
        add("already_running", "Minecraft is already running.", "Minecraft уже запущен.");
        add("folder_fail", "Could not open the folder", "Не удалось открыть папку");
        add("link_fail", "Could not open the link", "Не удалось открыть ссылку");
        add("modrinth_opened", "Opened Modrinth in its own window.", "Modrinth открыт в отдельном окне.");
        add("modrinth_fail", "Could not open Modrinth", "Не удалось открыть Modrinth");
        add("error_unknown", "Unknown error", "Неизвестная ошибка");
        add("exit_title", "Exit launcher", "Выход из лаунчера");
        add("exit_msg", "Minecraft is running. Stop the game and close 4Dan Launcher?",
                "Minecraft запущен. Остановить игру и закрыть 4Dan Launcher?");
        add("exit_yes", "STOP AND EXIT", "ОСТАНОВИТЬ И ВЫЙТИ");
        
        add("auto_download_java", "Auto-download Java", "Автоматически скачивать Java");
        add("auto_download_java_desc", "Automatically download the required Java version (8, 17, 21, 25) for each Minecraft build.",
                "Автоматически скачивать нужную версию Java (8, 17, 21, 25) для каждой сборки Minecraft.");
        add("clear_java_cache", "Clear Java cache", "Очистить кэш Java");
        add("cache_cleared", "Cache cleared", "Кэш очищен");
        add("cache_cleared_desc", "All downloaded Java runtimes have been removed.", "Все скачанные версии Java удалены.");
        add("cache_empty", "Cache is empty", "Кэш пуст");
        add("cache_empty_desc", "No downloaded Java runtimes found.", "Скачанных версий Java не найдено.");
        add("zoom", "Zoom", "Масштаб");
        add("zoom_title", "Restart to apply the zoom", "Перезапуск для смены масштаба");
        add("zoom_msg", "The new zoom takes effect when the launcher restarts. Restart now?", "Новый масштаб применится после перезапуска лаунчера. Перезапустить сейчас?");
        add("zoom_yes", "RESTART", "ПЕРЕЗАПУСТИТЬ");
        add("zoom_later", "The new zoom will apply the next time the launcher starts.", "Новый масштаб применится при следующем запуске лаунчера.");
        add("help", "Help", "Помощь");
        add("bug_hint", "Saves your description, system details and the console log to a file on this computer. Nothing is sent automatically.", "Сохраняет ваше описание, сведения о системе и журнал консоли в файл на этом компьютере. Ничего не отправляется автоматически.");
        add("bug_report", "REPORT A BUG", "СООБЩИТЬ ОБ ОШИБКЕ");
        add("bug_title", "Report a bug", "Сообщить об ошибке");
        add("bug_msg", "What happened, and what were you doing when it did?", "Что произошло и что вы делали в этот момент?");
        add("bug_save", "SAVE REPORT", "СОХРАНИТЬ ОТЧЁТ");
        add("bug_saved_title", "Report saved", "Отчёт сохранён");
        add("bug_saved", "Send this file to the developer:\n%s", "Отправьте этот файл разработчику:\n%s");
        add("bug_fail", "Could not save the report", "Не удалось сохранить отчёт");
        add("experimental", "Experimental", "Эксперименты");
        add("experimental_open", "EXPERIMENTAL SETTINGS", "ЭКСПЕРИМЕНТАЛЬНЫЕ НАСТРОЙКИ");
        add("exp_interface", "Interface", "Интерфейс");
        add("hide_console", "Hide console from the sidebar", "Скрыть консоль из боковой панели");
        add("hide_console_desc", "The console keeps recording. You can still open it from here.", "Консоль продолжает вести журнал. Открыть её можно отсюда.");
        add("open_console", "OPEN CONSOLE", "ОТКРЫТЬ КОНСОЛЬ");
        add("exp_content", "Resource packs, mods and shaders", "Ресурспаки, моды и шейдеры");
        add("exp_content_desc", "Coming soon: managing them right from the launcher. These buttons do not work yet.", "Скоро: управление ими прямо из лаунчера. Пока эти кнопки не работают.");
        add("resource_packs", "RESOURCE PACKS", "РЕСУРСПАКИ");
        add("mods_manage", "MODS", "МОДЫ");
        add("shaders", "SHADERS", "ШЕЙДЕРЫ");
    }

    private I18n() {}
    static void use(String value) { language = "ru".equalsIgnoreCase(value) ? "ru" : "en"; }
    static String t(String key) {
        String[] pair = STRINGS.get(key);
        return pair == null ? key : pair["ru".equals(language) ? 1 : 0];
    }
    static String f(String key, Object... args) { return String.format(t(key), args); }
}

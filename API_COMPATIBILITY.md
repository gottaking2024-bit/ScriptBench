# Совместимость со Scriptable

Таблица покрывает все 60 разделов официального API reference, включая глобальные объекты, плюс Camera из требований к проекту. Статус относится к классу целиком. Ссылки ведут к официальным спецификациям. [Справочник Scriptable](https://scriptable.app/docs/)

| Статус | Значение |
| --- | --- |
| Fully Supported | Публичная поверхность класса реализована и покрыта проверками проекта. |
| Partially Supported | Реализована часть методов или есть наблюдаемые ограничения. |
| Android Alternative | Публичные вызовы используют семантику Android. |
| Not Supported | API требует службы или среды iOS. |
| Not Implemented | Функция запланирована. Обращение завершится ошибкой. |

| API | Статус | Реализация и границы |
| --- | --- | --- |
| [Alert](https://scriptable.app/docs/reference/alert/) | Android Alternative | Действия, отмена, текстовые и защищённые поля, индекс выбора. Alert и sheet используют Android-диалог. |
| [args](https://scriptable.app/docs/reference/args/) | Partially Supported | `queryParameters`, `shortcutParameter`, `widgetParameter`. Системное меню передаёт исходник импорту. Входы Siri, уведомлений и iOS Share Extension отсутствуют. |
| [Calendar](https://scriptable.app/docs/reference/calendar/) | Not Implemented | Android Calendar Provider запланирован. |
| [CalendarEvent](https://scriptable.app/docs/reference/calendarevent/) | Not Implemented | Чтение и запись событий запланированы. |
| [CallbackURL](https://scriptable.app/docs/reference/callbackurl/) | Not Implemented | Протокол с ответными URL требует обработки обратных вызовов. |
| [Color](https://scriptable.app/docs/reference/color/) | Partially Supported | RGB/RGBA, HEX, цвета по имени, выбор светлого и тёмного цвета. Точные значения цветов Apple и рендеринг цветовых пространств могут отличаться. |
| [config](https://scriptable.app/docs/reference/config/) | Partially Supported | Работают `runsInApp`, `runsInWidget` и `widgetFamily`. Режимы Apple отключены. |
| [console](https://scriptable.app/docs/reference/console/) | Partially Supported | `log`, `warn`, `error`, `info`, `debug`; журнал ограничен размером и числом записей. |
| [Contact](https://scriptable.app/docs/reference/contact/) | Not Implemented | Android Contacts Provider запланирован. |
| [ContactsContainer](https://scriptable.app/docs/reference/contactscontainer/) | Not Implemented | Учётные записи контактов запланированы. |
| [ContactsGroup](https://scriptable.app/docs/reference/contactsgroup/) | Not Implemented | Группы контактов запланированы. |
| [Data](https://scriptable.app/docs/reference/data/) | Partially Supported | Base64, байты, текст с указанной Android-кодировкой, файлы, PNG и JPEG. Предел 2 МБ для транспорта. |
| [DateFormatter](https://scriptable.app/docs/reference/dateformatter/) | Android Alternative | Форматы даты/времени, произвольный шаблон, locale и разбор даты. Шаблоны форматирует `SimpleDateFormat`. |
| [DatePicker](https://scriptable.app/docs/reference/datepicker/) | Not Implemented | Android date/time picker запланирован. |
| [Device](https://scriptable.app/docs/reference/device/) | Android Alternative | Модель, версия Android, языки, заряд, яркость, звук, экран, тема и энергосбережение. Точная ориентация корпуса и установка глобальной яркости отсутствуют. |
| [Dictation](https://scriptable.app/docs/reference/dictation/) | Not Implemented | Android SpeechRecognizer запланирован. |
| [DocumentPicker](https://scriptable.app/docs/reference/documentpicker/) | Not Implemented | Приложение использует Android Storage Access Framework для импорта и экспорта. Запуск из скрипта запланирован. |
| [DrawContext](https://scriptable.app/docs/reference/drawcontext/) | Android Alternative | Фигуры, контуры, текст, картинки, прозрачность, масштаб экрана и поворот. Canvas, шрифты и сглаживание Android. |
| [FileManager](https://scriptable.app/docs/reference/filemanager/) | Partially Supported | `local()`, каталог документов, библиотеки, кэша и временных файлов. Чтение, запись, копирование, перемещение и метаданные внутри каталога скрипта. Службы iCloud, UTI, теги и закладки Apple недоступны. |
| [Font](https://scriptable.app/docs/reference/font/) | Android Alternative | Системные гарнитуры и размеры, веса, моноширинный шрифт и стили текста. Шрифты отрисовывает Android. |
| [Image](https://scriptable.app/docs/reference/image/) | Android Alternative | Размер, декодирование встроенными Android-кодеками, загрузка из `Data` и файлов, векторные команды холста. |
| [importModule](https://scriptable.app/docs/reference/importmodule/) | Partially Supported | CommonJS с кэшем в пределах запуска, путь в библиотеке, расширение `.js`, вложенный `index.js`. Импортируются одобренные скрипты. Пути iCloud и произвольная файловая система недоступны. |
| [Keychain](https://scriptable.app/docs/reference/keychain/) | Android Alternative | `contains`, `get`, `set`, `remove`. Секреты изолированы по скрипту и шифруются ключом Android Keystore. |
| [LinearGradient](https://scriptable.app/docs/reference/lineargradient/) | Android Alternative | Цвета, позиции и направление через Android Canvas. |
| [ListWidget](https://scriptable.app/docs/reference/listwidget/) | Partially Supported | Текст, стеки, даты, изображения, спейсеры, фон, URL, параметры, предпросмотр S/M/L/XL и `refreshAfterDate`. Элементы управления iOS и аксессуарные виджеты отсутствуют. |
| [Location](https://scriptable.app/docs/reference/location/) | Not Implemented | Доступ к Android LocationManager запланирован. |
| [Mail](https://scriptable.app/docs/reference/mail/) | Not Implemented | Системный выбор почтового клиента запланирован. |
| [Message](https://scriptable.app/docs/reference/message/) | Not Implemented | Запуск клиента сообщений запланирован. |
| [module](https://scriptable.app/docs/reference/module/) | Partially Supported | `module.exports`, `exports` внутри CommonJS, имя из библиотеки. |
| [Notification](https://scriptable.app/docs/reference/notification/) | Partially Supported | Одноразовые уведомления через WorkManager, список, отмена, каналы, основной URL и разрешения Android. Повторы, произвольные звуки, кнопки, значки и аргументы при открытии недоступны. |
| [Pasteboard](https://scriptable.app/docs/reference/pasteboard/) | Partially Supported | Чтение и запись текста при активном приложении. Изображения и фоновый ввод недоступны. |
| [Path](https://scriptable.app/docs/reference/path/) | Fully Supported | Линии, фигуры, кривые, перемещение и закрытие подконтура. |
| [Photos](https://scriptable.app/docs/reference/photos/) | Not Implemented | Android Photo Picker запланирован. |
| [Point](https://scriptable.app/docs/reference/point/) | Fully Supported | Координаты `x` и `y`. |
| [QuickLook](https://scriptable.app/docs/reference/quicklook/) | Not Implemented | Программатический предпросмотр файлов запланирован. |
| [Rect](https://scriptable.app/docs/reference/rect/) | Fully Supported | Размеры, начало и рассчитанные границы прямоугольника. |
| [RecurrenceRule](https://scriptable.app/docs/reference/recurrencerule/) | Not Implemented | Правила повторения календаря запланированы. |
| [RelativeDateTimeFormatter](https://scriptable.app/docs/reference/relativedatetimeformatter/) | Android Alternative | Числовые и именованные интервалы через Android ICU. Правила округления и переводы могут отличаться. |
| [Reminder](https://scriptable.app/docs/reference/reminder/) | Not Implemented | Сопоставление с задачами требует отдельного хранилища или интеграции с провайдером. |
| [Request](https://scriptable.app/docs/reference/request/) | Partially Supported | HTTPS с TLS, заголовки, методы, тело, тайм-аут, `load`, `loadString`, `loadJSON`, `loadImage`, метаданные. HTTP, multipart и `onRedirect` недоступны. |
| [Safari](https://scriptable.app/docs/reference/safari/) | Android Alternative | Открытие Android URI или HTTPS-страницы во встроенном WebView. |
| [Script](https://scriptable.app/docs/reference/script/) | Partially Supported | `name`, `complete`, `setWidget` и `setShortcutOutput`. Возвращённое значение доступно в приложении. Apple Shortcuts отсутствует. |
| [SFSymbol](https://scriptable.app/docs/reference/sfsymbol/) | Android Alternative | Небольшой словарь приблизительных символов, размеры и веса. Библиотека SF Symbols Apple не нужна. |
| [ShareSheet](https://scriptable.app/docs/reference/sharesheet/) | Android Alternative | Системное меню отправки текста и URL. Изображения и файлы из этого API недоступны. |
| [Size](https://scriptable.app/docs/reference/size/) | Fully Supported | `width` и `height`. |
| [Speech](https://scriptable.app/docs/reference/speech/) | Not Implemented | Android TextToSpeech запланирован. |
| [TextField](https://scriptable.app/docs/reference/textfield/) | Android Alternative | Текст, подсказка, пароль, типы клавиатур, выравнивание и внешний вид поля внутри Alert. |
| [Timer](https://scriptable.app/docs/reference/timer/) | Fully Supported | Одноразовые и повторяемые таймеры, миллисекунды, остановка. Таймеры живут в пределах выполнения скрипта. |
| [UITable](https://scriptable.app/docs/reference/uitable/) | Not Implemented | Интерактивный экран таблицы запланирован. |
| [UITableCell](https://scriptable.app/docs/reference/uitablecell/) | Not Implemented | Ячейки таблицы запланированы. |
| [UITableRow](https://scriptable.app/docs/reference/uitablerow/) | Not Implemented | Строки таблицы запланированы. |
| [URLScheme](https://scriptable.app/docs/reference/urlscheme/) | Android Alternative | `scriptbench://run`, открытие редактора/свойств, чтение параметров. Внешний запуск подтверждается в приложении. Поддержано преобразование ссылки виджета `scriptable:///run`. |
| [UUID](https://scriptable.app/docs/reference/uuid/) | Fully Supported | `UUID.string()` создаёт случайный UUID. |
| [WebView](https://scriptable.app/docs/reference/webview/) | Not Implemented | Совместимый объект WebView для скриптов запланирован. Встроенный браузер Safari работает отдельно. |
| [WidgetDate](https://scriptable.app/docs/reference/widgetdate/) | Partially Supported | Дата, время, относительный формат, смещение и таймер. Значения времени перерисовываются при обновлении виджета. |
| [WidgetImage](https://scriptable.app/docs/reference/widgetimage/) | Partially Supported | Размер, прозрачность, тонирование, скругление, рамка, подгонка/заполнение и URL. `containerRelativeShape` и особая семантика `resizable` отсутствуют. |
| [WidgetSpacer](https://scriptable.app/docs/reference/widgetspacer/) | Fully Supported | Фиксированный размер или распределение свободного места в стеке. |
| [WidgetStack](https://scriptable.app/docs/reference/widgetstack/) | Partially Supported | Вертикальная и горизонтальная компоновка, вложенные узлы, выравнивание, фон, рамка, отступы, промежутки и URL. Системные кнопки, переключатели, индикаторы и `setAction()` недоступны. |
| [WidgetText](https://scriptable.app/docs/reference/widgettext/) | Android Alternative | Текст, тень, шрифт, цвет, прозрачность, предел строк, выравнивание, минимальный масштаб и URL посредством Android StaticLayout. |
| [XMLParser](https://scriptable.app/docs/reference/xmlparser/) | Partially Supported | События документа, тегов, атрибутов, текста и ошибок. Обработка выполняется для ограниченного размера XML. DTD отклоняются. |
| Camera | Not Implemented | Android Camera Intent запланирован. |

## JavaScript

QuickJS поддерживает Promise, top-level await, ES-модули и CommonJS через `importModule()`. Загрузчик модулей использует только одобренные исходники из библиотеки. В каждой сессии доступны до восьми параллельных нативных операций. Объект `Intl` в текущей конфигурации QuickJS недоступен. Для работы с локалями доступны `DateFormatter` и `RelativeDateTimeFormatter`.

## Размеры и клики виджетов

Параметры каждого экземпляра хранятся отдельно. Семейство выбирается по размерам, которые сообщает лаунчер. Сценарий обновления работает через WorkManager. `refreshAfterDate` ограничивает обычные обновления по времени, а первичная настройка и изменение размера позволяют выполнить повторную отрисовку сразу.

Рендерер строит точные границы ссылок. В предпросмотре используется прямое попадание в эти границы. В RemoteViews позиция ссылки приближается сеткой 6×6. Ссылка всего виджета применяется вне дочерних областей. При отсутствии ссылки нажатие запускает привязанный скрипт.

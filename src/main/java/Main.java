import java.util.stream.Stream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Scanner;
import java.util.Set;
import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;

import java.io.IOException;
import java.io.BufferedWriter;
import java.io.File;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;

import javax.swing.JFileChooser;

import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.SupportedFileFormat;
import org.jaudiotagger.audio.exceptions.*;
import org.jaudiotagger.tag.TagException;
import org.jaudiotagger.tag.Tag;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.KeyNotFoundException;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectWriter;

public class Main {

    private static final Path PLAYLISTS_JSON_PATH = Path.of("playlists.json");

    private static final List<String> INVALID_CHARACTERS = List.of("\\", "/", ":", "*", "?", "\"", "<", ">", "|");

    private static final List<String> VALID_MATCHING_METHODS = List.of("contains", "exact match", "begins with",
            "ends with");

    private static final Set<FieldKey> SORTING_FIELDS = Set.of(FieldKey.TITLE, FieldKey.ARTIST, FieldKey.ALBUM,
            FieldKey.ALBUM_ARTIST, FieldKey.YEAR, FieldKey.TRACK, FieldKey.DISC_NO);
    private static final List<String> SORTING_PRESETS = List.of("Unsorted", "Track #", "Filename", "Year", "Duration",
            "Artist",
            "Album/Track #", "Artist/Album/Track #", "Date modified", "Shuffle (random sort)", "Title", "Path",
            "Album", "Artist/Album");

    public static void main(String[] args) {

        Scanner input = new Scanner(System.in);
        JFileChooser chooser = new JFileChooser();
        ObjectMapper mapper = new ObjectMapper();
        ObjectWriter writer = mapper.writerWithDefaultPrettyPrinter();

        List<PlaylistDefinition> playlists;
        try {
            playlists = readJSON(PLAYLISTS_JSON_PATH.toFile(), mapper);
        } catch (JacksonException e) {
            System.err.println("Error with playlists definition file " + PLAYLISTS_JSON_PATH.toFile().getName() + " ("
                    + e.getMessage() + ")");
            input.close();
            return;
        }

        int operation;
        if (playlists.isEmpty()) {
            operation = 1;
        } else {
            operation = setOperation(input);
        }

        if (operation == 1) {
            Path destinationPath = setDestination(input, chooser);
            if (destinationPath == null) {
                input.close();
                return;
            }

            List<Path> library = setLibraryFolders(input, chooser);
            if (library == null) {
                input.close();
                return;
            }

            Map<String, Criterion> criteria = setCriteria(input);
            if (criteria == null) {
                input.close();
                return;
            }

            String sortingPreset = setSortPreset(input);

            input.close();

            PlaylistDefinition newPlaylist = new PlaylistDefinition(destinationPath, library, criteria, sortingPreset);

            playlists.removeIf(playlist -> playlist.destination().equals(newPlaylist.destination()));

            playlists.add(newPlaylist);
            generatePlaylist(newPlaylist);

            writeJSON(playlists, writer);
        } else if (operation == 2) {
            for (PlaylistDefinition playlist : playlists) {
                generatePlaylist(playlist);
            }
            input.close();
        }
    }

    private static int setOperation(Scanner input) {
        // Ask wether to add a new playlist or regenerate existing ones
        int operation = 0;
        boolean valid = false;
        do {
            System.out.println("Create playlist (1) or regenerate existing playlists (2)?");
            try {
                int selection = Integer.parseInt(input.nextLine().trim());
                if (selection == 1 || selection == 2) {
                    valid = true;
                    operation = selection;
                } else {
                    System.err.println("Invalid selection");
                    valid = false;
                }
            } catch (NumberFormatException e) {
                System.err.println("Invalid selection (" + e.getMessage() + ")");
                valid = false;
            }
        } while (!valid);
        return operation;
    }

    private static List<PlaylistDefinition> readJSON(File playlistsJSON, ObjectMapper mapper) {
        // Get list of existing saved playlists
        if (playlistsJSON.exists()) {
            return mapper.readValue(playlistsJSON, new TypeReference<List<PlaylistDefinition>>() {
            });
        } else {
            return new ArrayList<>();
        }
    }

    private static Path setDestination(Scanner input, JFileChooser chooser) {
        // Set filename
        String filename;
        boolean valid = true;
        do {
            valid = true;
            System.out.print("Enter the destination filename: ");
            filename = input.nextLine().trim();
            if (filename.isEmpty()) {
                System.err.println("Filename cannot be empty");
                valid = false;
            } else {
                for (String character : INVALID_CHARACTERS) {
                    if (filename.contains(character)) {
                        valid = false;
                        System.err.println("Invalid character " + character + " found in filename");
                        break;
                    }
                }
                if (valid && !(filename.toLowerCase(Locale.ROOT).endsWith(".m3u8"))) {
                    filename += ".m3u8";
                }
            }
        } while (!valid);

        System.out.println(filename);

        // Set output location
        System.out.println("Choose the destination folder");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);

        int result = chooser.showOpenDialog(null);
        Path destinationPath;
        if (result == JFileChooser.APPROVE_OPTION) {
            Path destinationFolder = chooser.getSelectedFile().toPath();
            destinationPath = destinationFolder.resolve(filename);
            return destinationPath;
        } else {
            return null;
        }
    }

    private static List<Path> setLibraryFolders(Scanner input, JFileChooser chooser) {
        // Set list of folders to search tracks from
        List<Path> library = new ArrayList<>();
        boolean addAnother;
        do {
            if (library.size() == 0) {
                addAnother = true;
                System.out.println("Add a folder containing music files");
                int folderSelection = chooser.showOpenDialog(null);
                if (folderSelection == JFileChooser.APPROVE_OPTION) {
                    Path libraryFolder = chooser.getSelectedFile().toPath();
                    library.add(libraryFolder);
                } else {
                    return null;
                }
            } else {
                System.out.println("Add another folder (1) or continue to scanning (2)?");
                try {
                    int selection = Integer.parseInt(input.nextLine().trim());
                    if (selection == 1) {
                        addAnother = true;
                        int folderSelection = chooser.showOpenDialog(null);
                        if (folderSelection == JFileChooser.APPROVE_OPTION) {
                            Path libraryFolder = chooser.getSelectedFile().toPath();
                            library.add(libraryFolder);
                        } else {
                            addAnother = true;
                        }
                    } else if (selection == 2) {
                        addAnother = false;
                    } else {
                        System.err.println("Invalid selection");
                        addAnother = true;
                    }
                } catch (NumberFormatException e) {
                    System.err.println("Invalid selection (" + e.getMessage() + ")");
                    addAnother = true;
                }
            }
        } while (addAnother);
        return library;
    }

    private static Map<String, Criterion> setCriteria(Scanner input) {
        // Set the playlist filters
        Map<String, Criterion> criteria = new HashMap<>();
        FieldKey[] attributes = FieldKey.values();
        boolean addAnother;
        do {
            if (criteria.isEmpty()) {
                addAnother = true;

                // Ask type to filter
                String type;
                boolean valid;
                do {
                    System.out.println("Enter \"PATH\" or a Jaudiotagger-compatible attribute:");
                    String tempType = input.nextLine().trim();
                    if (tempType.equals("PATH")) {
                        type = tempType;
                        valid = true;
                    } else {
                        try {
                            type = FieldKey.valueOf(tempType).name();
                            valid = true;
                        } catch (IllegalArgumentException e) {
                            type = null;
                            System.err.println(
                                    "Please enter a valid attribute. Supported values are the following (Exact match):");
                            System.out.println("PATH, " + Arrays.toString(attributes));
                            valid = false;
                        }

                    }
                } while (!valid);

                // Ask matching method
                String matchingMethod;
                if (type.equals("PATH")) {
                    matchingMethod = "begins with";
                } else {
                    do {
                        System.out.println("Enter the matching method:");
                        String method = input.nextLine().trim();
                        if (VALID_MATCHING_METHODS.contains(method)) {
                            matchingMethod = method;
                            valid = true;
                        } else {
                            matchingMethod = null;
                            System.err.println(
                                    "Please enter a valid matching method. Supported values are the following (Exact match):");
                            System.out.println(VALID_MATCHING_METHODS);
                            valid = false;
                        }
                    } while (!valid);
                }

                // Set values of the selected type to filter
                List<String> values = new ArrayList<>();
                do {
                    System.out.println("Enter the " + type + " to filter (one at a time): ");
                    String newValue = input.nextLine().trim();
                    if (newValue.isEmpty()) {
                        System.err.println("Value cannot be empty.");
                        valid = false;
                    } else if (values.contains(newValue)) {
                        System.err.println("Value is already saved");
                        valid = false;
                    } else {
                        values.add(newValue);
                        valid = true;
                    }
                } while (!valid);

                criteria.put(type, new Criterion(matchingMethod, values));

                // Repeat
            } else {
                System.out.println("Add another criterion (1) or proceed to filtering (2)?");
                try {
                    int selection = Integer.parseInt(input.nextLine().trim());
                    if (selection == 1) {
                        addAnother = true;

                        String type;
                        boolean valid;
                        do {
                            System.out.println("Enter \"PATH\" or a Jaudiotagger-compatible attribute:");
                            String tempType = input.nextLine().trim();
                            if (tempType.equals("PATH")) {
                                type = tempType;
                                valid = true;
                            } else {
                                try {
                                    type = FieldKey.valueOf(tempType).name();
                                    valid = true;
                                } catch (IllegalArgumentException e) {
                                    type = null;
                                    System.err.println(
                                            "Please enter a valid attribute. Supported values are the following (Exact match):");
                                    System.out.println("PATH, " + Arrays.toString(attributes));
                                    valid = false;
                                }

                            }
                        } while (!valid);

                        String matchingMethod;
                        List<String> values;
                        if (criteria.keySet().contains(type)) {
                            matchingMethod = criteria.get(type).matchingMethod();
                            System.out
                                    .println("Type already saved, using previous matching method (" + matchingMethod
                                            + ")");
                            values = criteria.get(type).values();
                        } else {
                            if (type.equals("PATH")) {
                                matchingMethod = "begins with";
                            } else {
                                do {
                                    System.out.println("Enter the matching method:");
                                    String method = input.nextLine().trim();
                                    if (VALID_MATCHING_METHODS.contains(method)) {
                                        matchingMethod = method;
                                        valid = true;
                                    } else {
                                        matchingMethod = null;
                                        System.err.println(
                                                "Please enter a valid matching method. Supported values are the following (Exact match):");
                                        System.out.println(VALID_MATCHING_METHODS);
                                        valid = false;
                                    }
                                } while (!valid);
                            }
                            values = new ArrayList<>();
                        }

                        do {
                            String newValue;
                            System.out.println("Enter the " + type + " to filter (one at a time): ");
                            if (!values.isEmpty()) {
                                System.out.println("Press Enter to finish");
                            }
                            newValue = input.nextLine().trim();
                            if (newValue.isEmpty() && values.isEmpty()) {
                                System.err.println("Value cannot be empty.");
                                valid = false;
                            } else if (newValue.isEmpty()) {
                                valid = true;
                            } else if (values.contains(newValue)) {
                                System.err.println("Value is already saved");
                                valid = false;
                            } else {
                                values.add(newValue);
                                valid = true;
                            }
                        } while (!valid);

                        criteria.put(type, new Criterion(matchingMethod, values));
                    } else if (selection == 2) {
                        addAnother = false;
                    } else {
                        System.err.println("Invalid selection");
                        addAnother = true;
                    }
                } catch (NumberFormatException e) {
                    System.err.println("Invalid selection (" + e.getMessage() + ")");
                    addAnother = true;
                }
            }
        } while (addAnother);
        return criteria;
    }

    private static String setSortPreset(Scanner input) {
        // Set the sorting preset for the playlist
        String preset = null;
        boolean valid;
        do {
            System.out.println("Select one of the following sorting presets:");
            for (int i = 0; i < SORTING_PRESETS.size(); i++) {
                System.out.println("    " + i + " - " + SORTING_PRESETS.get(i));
            }
            try {
                int selection = Integer.parseInt(input.nextLine().trim());
                if (selection >= 0 && selection < SORTING_PRESETS.size()) {
                    preset = SORTING_PRESETS.get(selection);
                    valid = true;
                } else {
                    System.err.println("Invalid selection");
                    valid = false;
                }
            } catch (NumberFormatException e) {
                System.err.println("Invalid selection (" + e.getMessage() + ")");
                valid = false;
            }
        } while (!valid);
        return preset;
    }

    private static void generatePlaylist(PlaylistDefinition playlist) {
        // Creates the playlist from the definition record passed
        for (Path libraryPath : playlist.library()) {
            if (!Files.isDirectory(libraryPath)) {
                System.err.println("Skipping " + playlist.destination() + ": missing library folder " + libraryPath);
                return;
            }
        }
        List<Track> tracks = scanLibrary(playlist.library(), playlist.criteria());

        List<Track> filteredTracks = filterTracks(tracks, playlist.criteria());

        sortTracks(filteredTracks, playlist.sortPreset());

        writePlaylist(playlist.destination(), filteredTracks);
    }

    private static List<Track> scanLibrary(List<Path> library, Map<String, Criterion> criteria) {
        // Create list of Track objects only with useful tags from every music file in
        // library
        Set<String> tagsSet = new HashSet<>(criteria.keySet());
        SORTING_FIELDS.forEach(fieldKey -> {
            tagsSet.add(fieldKey.name());
        });
        Set<String> supportedFileFormats = new HashSet<>();
        for (SupportedFileFormat format : SupportedFileFormat.values()) {
            supportedFileFormats.add("." + format.getFilesuffix());
        }
        List<Track> tracks = new ArrayList<>();
        for (int i = 0; i < library.size(); i++) {
            if (Files.isDirectory(library.get(i))) {
                try (Stream<Path> paths = Files.walk(library.get(i))) {
                    Stream<Path> audioPaths = paths
                            .filter(Files::isRegularFile)
                            .filter(path -> supportedFileFormats.stream().anyMatch(extension -> path.getFileName()
                                    .toString().toLowerCase(Locale.ROOT).endsWith(extension)));
                    Stream<File> audioFiles = audioPaths.map(Path::toFile);
                    audioFiles.forEach(file -> {
                        try {
                            AudioFile f = AudioFileIO.read(file);
                            Tag tag = f.getTag();
                            Map<String, String> tags = new HashMap<>();
                            Track track;
                            if (tag != null) {
                                for (String key : tagsSet) {
                                    if (key.equals("PATH")) {
                                        continue;
                                    }
                                    try {
                                        String value = tag.getFirst(FieldKey.valueOf(key));
                                        if (!value.isEmpty()) {
                                            tags.put(key, value);
                                        }
                                    } catch (KeyNotFoundException e) {
                                        System.err.println(
                                                "Error with key " + key + " on file " + file + ": " + e.getMessage());
                                    }
                                }
                            }
                            track = new Track(file.toPath(), tags, f.getAudioHeader().getTrackLength(),
                                    Files.getLastModifiedTime(file.toPath()).toMillis());
                            tracks.add(track);
                        } catch (CannotReadException e) {
                            System.err.println(file + " couldn't be read");
                        } catch (IOException e) {
                            System.err.println("Error with file " + file + ": " + e.getMessage());
                        } catch (TagException e) {
                            System.err.println("Error with tags on file " + file + ": " + e.getMessage());
                        } catch (ReadOnlyFileException e) {
                            System.err.println(file + " is a read only file");
                        } catch (InvalidAudioFrameException e) {
                            System.err.println("Error with audio on file " + file + ": " + e.getMessage());
                        }
                    });
                } catch (IOException e) {
                    System.err.println("Error reading directory");
                }
            } else {
                System.out.println(library.get(i) + " is not a valid path");
            }
        }
        System.out.println("Found " + tracks.size() + " tracks");
        return tracks;
    }

    private static List<Track> filterTracks(List<Track> tracks, Map<String, Criterion> criteria) {
        // Remove tracks from the list that don't meet the criteria using the set
        // matching method
        List<Track> filteredTracks = new ArrayList<>(tracks);
        for (Map.Entry<String, Criterion> entry : criteria.entrySet()) {
            String type = entry.getKey();
            String matchingMethod = entry.getValue().matchingMethod();
            List<String> values = entry.getValue().values();

            System.out.println(type + " - " + values + " (" + matchingMethod + ")");

            filteredTracks.removeIf(track -> {
                if (!type.equals("PATH")) {
                    if (track.tags().get(type) != null) {
                        return !values.stream()
                                .anyMatch(filter -> matchesWithMethod(track.tags().get(type), filter, matchingMethod));
                    } else {
                        return true;
                    }
                } else {
                    return !values.stream()
                            .anyMatch(filter -> matchesWithMethod(track.path().toString(), filter, matchingMethod));
                }
            });
        }
        return filteredTracks;
    }

    private static boolean matchesWithMethod(String v, String f, String m) {
        String value = v.toLowerCase(Locale.ROOT);
        String filter = f.toLowerCase(Locale.ROOT);
        return switch (m) {
            case "contains" -> value.contains(filter);
            case "exact match" -> value.equals(filter);
            case "begins with" -> value.startsWith(filter);
            case "ends with" -> value.endsWith(filter);
            default -> throw new IllegalArgumentException(m + " isn't a valid matching method");
        };
    }

    private static void sortTracks(List<Track> tracks, String sortPreset) {
        // Sort list of tracks based on set sorting preset
        switch (sortPreset) {
            case "Unsorted" -> {
            }
            case "Track #" -> tracks.sort(Comparator.comparing(track -> sortNumberHelper(track, FieldKey.TRACK),
                    Comparator.nullsLast(Comparator.naturalOrder())));
            case "Filename" -> tracks.sort(Comparator.comparing(track -> track.path().getFileName().toString(),
                    String.CASE_INSENSITIVE_ORDER));
            case "Year" -> tracks.sort(Comparator.comparing(track -> sortNumberHelper(track, FieldKey.YEAR),
                    Comparator.nullsLast(Comparator.naturalOrder())));
            case "Duration" -> tracks.sort(Comparator.comparingInt((Track track) -> track.duration()).reversed());
            case "Artist" ->
                tracks.sort(Comparator.comparing(track -> sortTextHelper(track, FieldKey.ARTIST, "Unknown Artist"),
                        String.CASE_INSENSITIVE_ORDER));
            case "Album/Track #" -> tracks.sort(Comparator
                    .comparing((Track track) -> sortTextHelper(track, FieldKey.ALBUM, "Unknown Album"),
                            String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(track -> sortNumberHelper(track, FieldKey.DISC_NO),
                            Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(track -> sortNumberHelper(track, FieldKey.TRACK),
                            Comparator.nullsLast(Comparator.naturalOrder())));
            case "Artist/Album/Track #" -> tracks.sort(Comparator
                    .comparing((Track track) -> sortTextHelper(track, FieldKey.ARTIST, "Unknown Artist"),
                            String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(track -> sortTextHelper(track, FieldKey.ALBUM, "Unknown Album"),
                            String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(track -> sortNumberHelper(track, FieldKey.DISC_NO),
                            Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(track -> sortNumberHelper(track, FieldKey.TRACK),
                            Comparator.nullsLast(Comparator.naturalOrder())));
            case "Date modified" -> tracks.sort(Comparator.comparingLong(track -> track.dateModified()));
            case "Shuffle (random sort)" -> Collections.shuffle(tracks);
            case "Title" -> tracks.sort(Comparator.comparing(
                    track -> sortTextHelper(track, FieldKey.TITLE, track.path().getFileName().toString()),
                    String.CASE_INSENSITIVE_ORDER));
            case "Path" ->
                tracks.sort(Comparator.comparing(track -> track.path().toString(), String.CASE_INSENSITIVE_ORDER));
            case "Album" ->
                tracks.sort(Comparator.comparing(track -> sortTextHelper(track, FieldKey.ALBUM, "Unknown Album"),
                        String.CASE_INSENSITIVE_ORDER));
            case "Artist/Album" -> tracks.sort(Comparator
                    .comparing((Track track) -> sortTextHelper(track, FieldKey.ARTIST, "Unknown Artist"),
                            String.CASE_INSENSITIVE_ORDER)
                    .thenComparing(track -> sortTextHelper(track, FieldKey.ALBUM, "Unknown Album"),
                            String.CASE_INSENSITIVE_ORDER));
            default -> throw new IllegalArgumentException("Unknown preset " + sortPreset);
        }
    }

    private static String sortTextHelper(Track track, FieldKey key, String fallback) {
        return track.tags().getOrDefault(key.name(), fallback);
    }

    private static Integer sortNumberHelper(Track track, FieldKey key) {
        String number = track.tags().get(key.name());
        if (number == null) {
            return null;
        }
        try {
            return Integer.parseInt(number.split("/")[0].split("-")[0].trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static void writePlaylist(Path destinationPath, List<Track> filteredTracks) {
        // From the filtered list, write each track path to a .m3u8 file in the set
        // destination with the set filename
        try (BufferedWriter fileWriter = Files.newBufferedWriter(destinationPath, StandardCharsets.UTF_8)) {
            for (Track track : filteredTracks) {
                fileWriter.write(track.path().toString() + "\r\n");
            }
            System.out.println("Playlist created with " + filteredTracks.size() + " tracks");
        } catch (IOException e) {
            System.err.println("An error occured");
            e.printStackTrace();
        }
    }

    private static void writeJSON(List<PlaylistDefinition> playlists, ObjectWriter writer) {
        // Create JSON file with playlist definitions or append them if it already
        // exists
        writer.writeValue(PLAYLISTS_JSON_PATH.toFile(), playlists);
    }
}

package com.yahia.angleswitcher;

/** The driver choices Android supports for a single app. */
enum Driver {
    DEFAULT("Default", "Android decides"),
    NATIVE("Phone maker's driver", "Always use the built-in OpenGL driver"),
    ANGLE("ANGLE", "OpenGL running on Vulkan"),
    UPDATED("Updated driver", "Newer driver package from the maker"),
    PRERELEASE("Test driver", "Pre-release driver package from the maker");

    final String title;
    final String description;

    Driver(String title, String description) {
        this.title = title;
        this.description = description;
    }
}

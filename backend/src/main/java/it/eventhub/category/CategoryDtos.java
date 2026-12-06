package it.eventhub.category;

import it.eventhub.domain.Category;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class CategoryDtos {

    private CategoryDtos() {
    }

    public record CategoryRequest(@NotBlank @Size(max = 100) String name, @Size(max = 2000) String description) {
    }

    public record CategoryDto(Long id, String name, String description) {

        public static CategoryDto from(Category c) {
            return new CategoryDto(c.getId(), c.getName(), c.getDescription());
        }
    }
}

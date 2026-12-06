package it.eventhub.category;

import it.eventhub.category.CategoryDtos.CategoryDto;
import it.eventhub.category.CategoryDtos.CategoryRequest;
import it.eventhub.domain.Category;
import it.eventhub.domain.CategoryRepository;
import it.eventhub.domain.EventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
public class CategoryService {

    private final CategoryRepository categories;
    private final EventRepository events;

    @Transactional(readOnly = true)
    public List<CategoryDto> list() {
        return categories.findAll(Sort.by("name")).stream().map(CategoryDto::from).toList();
    }

    @Transactional
    public CategoryDto create(CategoryRequest req) {
        Category c = new Category();
        return save(c, req);
    }

    @Transactional
    public CategoryDto update(Long id, CategoryRequest req) {
        return save(getById(id), req);
    }

    @Transactional
    public void delete(Long id) {
        Category c = getById(id);
        if (events.existsByCategoryId(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Category is used by some events");
        }
        categories.delete(c);
    }

    /** Finds the category or throws 404. Also used by EventService. */
    public Category getById(Long id) {
        return categories.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Category not found"));
    }

    private CategoryDto save(Category c, CategoryRequest req) {
        c.setName(req.name().trim());
        c.setDescription(req.description());
        // Flush now: a duplicate name breaks the UNIQUE constraint here, and GlobalExceptionHandler turns it into 409.
        return CategoryDto.from(categories.saveAndFlush(c));
    }
}

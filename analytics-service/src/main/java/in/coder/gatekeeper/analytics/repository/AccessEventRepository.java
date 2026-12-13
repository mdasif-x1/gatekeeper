package in.coder.gatekeeper.analytics.repository;

import in.coder.gatekeeper.analytics.model.AccessEventDocument;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface AccessEventRepository extends MongoRepository<AccessEventDocument, String> {
}

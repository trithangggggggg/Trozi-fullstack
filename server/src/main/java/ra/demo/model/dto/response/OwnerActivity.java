package ra.demo.model.dto.response;

public record OwnerActivity(Rate responses, Rate cancellations, Rate refunds) {
    public record Rate(long hits, long total) {}
}

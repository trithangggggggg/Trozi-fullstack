package ra.demo.service.impl.landlord;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ra.demo.exception.CustomException;
import ra.demo.model.dto.request.RoommateRequest;
import ra.demo.model.dto.response.RoommateResponse;
import ra.demo.model.entity.Contract;
import ra.demo.model.entity.Roommate;
import ra.demo.model.enums.ContractStatus;
import ra.demo.repository.ContractRepository;
import ra.demo.repository.RoommateRepository;
import ra.demo.service.landlord.RoommateService;

@Service
@RequiredArgsConstructor
public class RoommateServiceImpl implements RoommateService {

    private final RoommateRepository roommateRepository;
    private final ContractRepository contractRepository;

    @Override
    @Transactional
    public RoommateResponse addRoommate(Long userId, Long contractId, RoommateRequest request) {
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy hợp đồng"));

        checkPermission(contract, userId);

        if (contract.getStatus() != ContractStatus.ACTIVE) {
            throw CustomException.conflict("Chỉ có thể thêm người ở ghép cho hợp đồng đang hiệu lực");
        }

        if (roommateRepository.existsByContractIdAndCmnd(contractId, request.getCmnd())) {
            throw CustomException.conflict("CMND/CCCD đã được đăng ký trong hợp đồng này");
        }

        // Kiểm tra sức chứa (Người đại diện + số người ở ghép hiện tại)
        int currentOccupants = 1 + roommateRepository.countByContractId(contractId);
        Integer maxCapacity = contract.getRoom().getMaxCapacity();
        if (maxCapacity != null && currentOccupants >= maxCapacity) {
            throw CustomException.conflict("Phòng đã đạt sức chứa tối đa (" + maxCapacity + " người)");
        }

        Roommate roommate = Roommate.builder()
                .contract(contract)
                .fullName(request.getFullName())
                .dob(request.getDob())
                .cmnd(request.getCmnd())
                .phoneNumber(request.getPhoneNumber())
                .build();

        roommate = roommateRepository.save(roommate);
        return RoommateResponse.from(roommate, contract.getLandlord().getId().equals(userId));
    }

    @Override
    public List<RoommateResponse> getRoommatesByContract(Long userId, Long contractId) {
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy hợp đồng"));
        
        checkPermission(contract, userId);

        boolean landlordView = contract.getLandlord().getId().equals(userId);
        return roommateRepository.findByContractId(contractId).stream()
                .map(roommate -> RoommateResponse.from(roommate, landlordView))
                .toList();
    }

    @Override
    @Transactional
    public void removeRoommate(Long userId, Long roommateId) {
        Roommate roommate = roommateRepository.findById(roommateId)
                .orElseThrow(() -> CustomException.notFound("Không tìm thấy người ở ghép"));

        checkPermission(roommate.getContract(), userId);

        if (roommate.getContract().getStatus() != ContractStatus.ACTIVE) {
            throw CustomException.conflict("Chỉ có thể xóa người ở ghép của hợp đồng đang hiệu lực");
        }

        roommateRepository.delete(roommate);
    }

    private void checkPermission(Contract contract, Long userId) {
        boolean isTenant = contract.getTenant().getId().equals(userId);
        boolean isLandlord = contract.getLandlord().getId().equals(userId);

        if (!isTenant && !isLandlord) {
            throw CustomException.forbidden("Bạn không có quyền thao tác trên hợp đồng này");
        }
    }
}

package com.nexos.storage;

import com.fasterxml.jackson.databind.JsonNode;
import com.nexos.agent.AgentOperationsService;
import org.springframework.stereotype.Service;

@Service
public class StorageService {
    private final AgentOperationsService agentOperations;

    public StorageService(AgentOperationsService agentOperations) {
        this.agentOperations = agentOperations;
    }

    public JsonNode unmount(String device, String mountName, String filesystem) {
        return agentOperations.unmount(device, mountName, filesystem);
    }

    public JsonNode mount(String device, String mountName, String filesystem) {
        return agentOperations.mount(device, mountName, filesystem);
    }
}
